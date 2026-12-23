"""Step 4: answers from our own documents (RAG over pgvector).

Two sources, neither with any personal data:
- the how-to notes in mgps-agent/knowledge/help.md, one chunk per "## " section;
- the franchise curriculum library (backend resources), one chunk per track-week (theme, outcome,
  checklist) and one per track-week-day (the periods).

Chunks are embedded with Gemini (RETRIEVAL_DOCUMENT) into a pgvector table. Only chunks whose text
changed are embedded again, so a restart costs nothing, and a run cut short by the free tier's limit
carries on at the next start. Questions are embedded as RETRIEVAL_QUERY and matched by cosine distance.
"""
from __future__ import annotations

import hashlib
import json
import logging
import os
import re
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Any

log = logging.getLogger("mgps-agent.knowledge")

EMBED_MODEL = os.environ.get("EMBED_MODEL", "gemini-embedding-001")
DIM = 768
KNOWLEDGE_DIR = Path(os.environ.get("KNOWLEDGE_DIR", "/app/knowledge"))
MIN_SCORE = float(os.environ.get("KNOWLEDGE_MIN_SCORE", "0.6"))
BATCH = 50
PACE_SECONDS = float(os.environ.get("EMBED_PACE_SECONDS", "35"))
TRACKS = {"PLAY_NURSERY": "Playgroup and Nursery", "LKG": "LKG", "UKG": "UKG"}
DAYS = {"MONDAY": "Monday", "TUESDAY": "Tuesday", "WEDNESDAY": "Wednesday", "THURSDAY": "Thursday",
        "FRIDAY": "Friday", "SATURDAY": "Saturday"}


@dataclass(frozen=True)
class Chunk:
    id: str
    source: str
    title: str
    body: str
    # Metadata for exact filters: embeddings match meaning, not "week 7".
    track: str | None = None
    week: int | None = None

    @property
    def hash(self) -> str:
        return hashlib.sha256(f"{EMBED_MODEL}|{DIM}|{self.title}\n{self.body}".encode()).hexdigest()


# --------------------------------------------------------------------------- chunking

def help_chunks(path: Path) -> list[Chunk]:
    text = path.read_text(encoding="utf-8")
    out = []
    for part in re.split(r"\n## ", text)[1:]:
        title, _, body = part.partition("\n")
        slug = re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-")
        out.append(Chunk(f"help:{slug}", "help", title.strip(), " ".join(body.split())))
    return out


def curriculum_chunks(root: Path) -> list[Chunk]:
    calendar = {w["weekNo"]: w for w in json.loads((root / "calendar.json").read_text(encoding="utf-8"))["weeks"]}
    out = []
    for track_dir in sorted((root / "tracks").iterdir()):
        track = TRACKS.get(track_dir.name, track_dir.name)
        for f in sorted(track_dir.glob("week-*.json")):
            w = json.loads(f.read_text(encoding="utf-8"))
            n = w["weekNo"]
            cal = calendar.get(n, {})
            where = f"{track}, week {n}" + (f" ({cal['month']}, {cal['phase'].title()} phase)" if cal.get("month") else "")
            days = w.get("days") or []
            summary = [f"Theme: {cal['theme']}." if cal.get("theme") else "",
                       f"Learning outcome: {w.get('learningOutcome') or ''}",
                       "Checklist: " + "; ".join(w.get("assessmentChecklist") or []) + ".",
                       "Days: " + "; ".join(f"{DAYS.get(d['day'], d['day'])}: {d.get('title', '')}" for d in days) + ".",
                       f"Note: {w['trackNote']}" if w.get("trackNote") else ""]
            out.append(Chunk(f"cur:{track_dir.name}:{n:02d}", "curriculum", f"{where}: {w.get('title', '')}",
                             " ".join(s for s in summary if s), track_dir.name, n))
            for d in days:
                periods = []
                for p in d.get("periods") or []:
                    steps = " ".join(p.get("steps") or [])
                    periods.append(f"P{p.get('periodNo')} {p.get('subject', '')} ({p.get('learningDomain', '')}): {p.get('topic', '')}. "
                                   f"{p.get('objective', '')} Materials: {p.get('materials', '')}. Steps: {steps} "
                                   f"Check: {p.get('assessment', '')}")
                body = " ".join(periods) + (f" Home connection: {d['homeConnection']}" if d.get("homeConnection") else "")
                out.append(Chunk(f"cur:{track_dir.name}:{n:02d}:{d['day']}", "curriculum",
                                 f"{where}, {DAYS.get(d['day'], d['day'])}: {d.get('title', '')}", body, track_dir.name, n))
    return out


def all_chunks() -> list[Chunk]:
    chunks = []
    if (KNOWLEDGE_DIR / "help.md").exists():
        chunks += help_chunks(KNOWLEDGE_DIR / "help.md")
    if (KNOWLEDGE_DIR / "curriculum" / "calendar.json").exists():
        chunks += curriculum_chunks(KNOWLEDGE_DIR / "curriculum")
    return chunks


# --------------------------------------------------------------------------- store

def _connect():
    import psycopg
    from pgvector.psycopg import register_vector
    conn = psycopg.connect(host=os.environ.get("VECTOR_DB_HOST", "vector"), port=int(os.environ.get("VECTOR_DB_PORT", "5432")),
                           dbname=os.environ.get("VECTOR_DB_NAME", "knowledge"), user=os.environ.get("VECTOR_DB_USER", "agent"),
                           password=os.environ.get("VECTOR_DB_PASSWORD", ""), connect_timeout=5, autocommit=True)
    conn.execute("CREATE EXTENSION IF NOT EXISTS vector")
    register_vector(conn)
    return conn


def configured() -> bool:
    return bool(os.environ.get("VECTOR_DB_PASSWORD"))


def _embed(client, texts: list[str], titles: list[str] | None, task: str) -> list[list[float]]:
    from google.genai import types
    if titles:  # a title helps document embeddings; one request per title-sharing batch is not possible, so fold it in
        texts = [f"{t}\n{b}" for t, b in zip(titles, texts)]
    res = client.models.embed_content(model=EMBED_MODEL, contents=texts,
                                      config=types.EmbedContentConfig(task_type=task, output_dimensionality=DIM))
    return [e.values for e in res.embeddings]


def sync(client) -> dict[str, int]:
    """Brings the table in line with the documents: embeds new or changed chunks, drops removed ones."""
    chunks = all_chunks()
    with _connect() as conn:
        conn.execute(f"""CREATE TABLE IF NOT EXISTS knowledge (
            id text PRIMARY KEY, source text NOT NULL, title text NOT NULL, body text NOT NULL,
            hash text NOT NULL, embedding vector({DIM}), updated_at timestamptz NOT NULL DEFAULT now())""")
        conn.execute("ALTER TABLE knowledge ADD COLUMN IF NOT EXISTS track text")
        conn.execute("ALTER TABLE knowledge ADD COLUMN IF NOT EXISTS week int")
        conn.execute("CREATE INDEX IF NOT EXISTS knowledge_embedding ON knowledge USING hnsw (embedding vector_cosine_ops)")
        have = dict(conn.execute("SELECT id, hash FROM knowledge WHERE embedding IS NOT NULL").fetchall())
        wanted = {c.id for c in chunks}
        gone = [i for i in have if i not in wanted]
        if gone:
            conn.execute("DELETE FROM knowledge WHERE id = ANY(%s)", (gone,))
        todo = [c for c in chunks if have.get(c.id) != c.hash]
        done = 0
        for start in range(0, len(todo), BATCH):
            batch = todo[start:start + BATCH]
            for attempt in range(4):
                try:
                    vectors = _embed(client, [c.body for c in batch], [c.title for c in batch], "RETRIEVAL_DOCUMENT")
                    break
                except Exception as e:  # noqa: BLE001 - the free tier answers 429 when busy
                    code = getattr(e, "code", None)
                    if code in (429, 503) and attempt < 3:
                        time.sleep(30 * (attempt + 1))
                        continue
                    log.warning("embedding stopped after %d of %d chunks (%s); the next start carries on", done, len(todo), code or type(e).__name__)
                    return {"chunks": len(chunks), "embedded": done, "left": len(todo) - done, "removed": len(gone)}
            with conn.cursor() as cur:
                for c, v in zip(batch, vectors):
                    cur.execute("""INSERT INTO knowledge (id, source, title, body, hash, embedding) VALUES (%s, %s, %s, %s, %s, %s)
                                   ON CONFLICT (id) DO UPDATE SET source = EXCLUDED.source, title = EXCLUDED.title, body = EXCLUDED.body,
                                   hash = EXCLUDED.hash, embedding = EXCLUDED.embedding, updated_at = now()""",
                                (c.id, c.source, c.title, c.body, c.hash, _vector(v)))
            done += len(batch)
            if start + BATCH < len(todo):
                time.sleep(PACE_SECONDS)  # the free tier allows about 100 texts a minute
        # Metadata is not part of the embedding: refresh it for every chunk, no model call needed.
        with conn.cursor() as cur:
            cur.executemany("UPDATE knowledge SET track = %s, week = %s WHERE id = %s", [(c.track, c.week, c.id) for c in chunks])
    return {"chunks": len(chunks), "embedded": done, "left": 0, "removed": len(gone)}


def _vector(values: list[float]):
    import numpy as np
    return np.array(values, dtype=np.float32)


def search(client, query: str, source: str = "any", track: str | None = None, week: int | None = None,
           k: int = 4) -> list[dict[str, Any]]:
    [v] = _embed(client, [query], None, "RETRIEVAL_QUERY")
    sql = "SELECT title, body, source, 1 - (embedding <=> %s) AS score FROM knowledge WHERE embedding IS NOT NULL"
    args: list[Any] = [_vector(v)]
    if source in ("help", "curriculum"):
        sql += " AND source = %s"
        args.append(source)
    if track in TRACKS:
        sql += " AND track = %s"
        args.append(track)
    if week:
        sql += " AND week = %s"
        args.append(int(week))
    sql += " ORDER BY embedding <=> %s LIMIT %s"
    args += [_vector(v), k]
    with _connect() as conn:
        rows = conn.execute(sql, args).fetchall()
    # With an exact track or week filter the rows already fit, so the score floor is relaxed.
    floor = MIN_SCORE - 0.1 if (track in TRACKS or week) else MIN_SCORE
    return [{"title": t, "text": b, "source": s, "score": round(float(sc), 3)} for t, b, s, sc in rows if sc >= floor]

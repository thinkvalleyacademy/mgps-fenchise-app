package com.mgps.curriculum.library;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Head office's curriculum, kept in the master database: one editable draft and numbered,
 * read-only releases published from it, plus a record of which release was pushed to which branch.
 *
 * <p>Always talks to the master database directly, so a branch can look up the release it was
 * given while its own request runs against the branch database.
 */
@Component
public class CurriculumReleaseStore {

    public record DraftInfo(LocalDateTime updatedAt, String updatedBy, boolean changedSincePublish) {
    }

    public record ReleaseInfo(int version, String title, String notes, LocalDateTime publishedAt, String publishedBy) {
    }

    public record PushRecord(int version, UUID schoolId, LocalDateTime pushedAt, String pushedBy, boolean ok,
                             String message) {
    }

    private final JdbcTemplate jdbc;
    private final CurriculumLibrary library;
    private final ObjectMapper mapper = new ObjectMapper()
        .findAndRegisterModules()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final Map<Integer, TemplateContent> releaseCache = new ConcurrentHashMap<>();
    private volatile TemplateContent draftCache;
    private volatile boolean tablesReady;

    public CurriculumReleaseStore(@Qualifier("masterDataSource") DataSource masterDataSource, CurriculumLibrary library) {
        this.jdbc = new JdbcTemplate(masterDataSource);
        this.library = library;
    }

    // ---------------------------------------------------------------- draft

    /** Head office's working copy; starts as the built-in curriculum. */
    public synchronized TemplateContent draft() {
        ensureTables();
        if (draftCache != null) {
            return draftCache;
        }
        List<String> rows = jdbc.queryForList("SELECT content FROM curriculum_template_draft WHERE id = 1", String.class);
        if (rows.isEmpty()) {
            TemplateContent initial = library.toContent();
            jdbc.update("INSERT INTO curriculum_template_draft (id, content, updated_at, updated_by, changed) VALUES (1, ?, ?, ?, false)",
                write(initial), Timestamp.valueOf(LocalDateTime.now()), "Built-in curriculum");
            draftCache = initial;
        } else {
            draftCache = read(rows.get(0));
        }
        return draftCache;
    }

    public synchronized void saveDraft(TemplateContent content, String byName) {
        draft();
        jdbc.update("UPDATE curriculum_template_draft SET content = ?, updated_at = ?, updated_by = ?, changed = true WHERE id = 1",
            write(content), Timestamp.valueOf(LocalDateTime.now()), byName);
        draftCache = content;
    }

    public DraftInfo draftInfo() {
        draft();
        return jdbc.queryForObject("SELECT updated_at, updated_by, changed FROM curriculum_template_draft WHERE id = 1",
            (rs, i) -> new DraftInfo(toLocal(rs.getTimestamp(1)), rs.getString(2), rs.getBoolean(3)));
    }

    /** Throw away draft edits: the draft becomes the latest release again (or the built-in curriculum). */
    public synchronized void resetDraft(String byName) {
        TemplateContent base = latestRelease().map(r -> release(r.version()).orElseThrow()).orElseGet(library::toContent);
        draft();
        jdbc.update("UPDATE curriculum_template_draft SET content = ?, updated_at = ?, updated_by = ?, changed = false WHERE id = 1",
            write(base), Timestamp.valueOf(LocalDateTime.now()), byName);
        draftCache = base;
    }

    // ---------------------------------------------------------------- releases

    /** Freeze the current draft as the next numbered release. */
    public synchronized ReleaseInfo publish(String title, String notes, String byName) {
        TemplateContent content = draft();
        Integer max = jdbc.queryForObject("SELECT COALESCE(MAX(version), 0) FROM curriculum_releases", Integer.class);
        int version = (max == null ? 0 : max) + 1;
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO curriculum_releases (version, title, notes, content, published_at, published_by) VALUES (?, ?, ?, ?, ?, ?)",
            version, title, notes, write(content), Timestamp.valueOf(now), byName);
        jdbc.update("UPDATE curriculum_template_draft SET changed = false WHERE id = 1");
        releaseCache.put(version, content);
        return new ReleaseInfo(version, title, notes, now, byName);
    }

    public List<ReleaseInfo> releases() {
        ensureTables();
        return jdbc.query("SELECT version, title, notes, published_at, published_by FROM curriculum_releases ORDER BY version DESC",
            (rs, i) -> new ReleaseInfo(rs.getInt(1), rs.getString(2), rs.getString(3), toLocal(rs.getTimestamp(4)), rs.getString(5)));
    }

    public Optional<ReleaseInfo> latestRelease() {
        return releases().stream().findFirst();
    }

    public Optional<ReleaseInfo> releaseInfo(int version) {
        return releases().stream().filter(r -> r.version() == version).findFirst();
    }

    public Optional<TemplateContent> release(int version) {
        ensureTables();
        TemplateContent cached = releaseCache.get(version);
        if (cached != null) {
            return Optional.of(cached);
        }
        List<String> rows = jdbc.queryForList("SELECT content FROM curriculum_releases WHERE version = ?", String.class, version);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        TemplateContent content = read(rows.get(0));
        releaseCache.put(version, content);
        return Optional.of(content);
    }

    // ---------------------------------------------------------------- pushes

    public void recordPush(int version, UUID schoolId, String byName, boolean ok, String message) {
        ensureTables();
        jdbc.update("INSERT INTO curriculum_release_pushes (id, version, school_id, pushed_at, pushed_by, ok, message) VALUES (?, ?, ?, ?, ?, ?, ?)",
            UUID.randomUUID(), version, schoolId, Timestamp.valueOf(LocalDateTime.now()), byName, ok, message);
    }

    /** The newest release successfully pushed to this branch, if any. */
    public Optional<Integer> latestPushedVersion(UUID schoolId) {
        ensureTables();
        Integer version = jdbc.queryForObject(
            "SELECT MAX(version) FROM curriculum_release_pushes WHERE school_id = ? AND ok = true", Integer.class, schoolId);
        return Optional.ofNullable(version);
    }

    /** Each branch's most recent push attempt. */
    public Map<UUID, PushRecord> lastPushBySchool() {
        ensureTables();
        Map<UUID, PushRecord> result = new HashMap<>();
        jdbc.query("""
            SELECT DISTINCT ON (school_id) version, school_id, pushed_at, pushed_by, ok, message
            FROM curriculum_release_pushes ORDER BY school_id, pushed_at DESC
            """, rs -> {
            PushRecord p = new PushRecord(rs.getInt(1), rs.getObject(2, UUID.class), toLocal(rs.getTimestamp(3)),
                rs.getString(4), rs.getBoolean(5), rs.getString(6));
            result.put(p.schoolId(), p);
        });
        return result;
    }

    /** How many branches each release has been pushed to (successfully). */
    public Map<Integer, Integer> branchesPerRelease() {
        ensureTables();
        Map<Integer, Integer> result = new HashMap<>();
        jdbc.query("SELECT version, COUNT(DISTINCT school_id) FROM curriculum_release_pushes WHERE ok = true GROUP BY version",
            rs -> {
                result.put(rs.getInt(1), rs.getInt(2));
            });
        return result;
    }

    // ---------------------------------------------------------------- plumbing

    private void ensureTables() {
        if (tablesReady) {
            return;
        }
        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS curriculum_template_draft (
                id          INTEGER PRIMARY KEY,
                content     TEXT NOT NULL,
                updated_at  TIMESTAMP NOT NULL,
                updated_by  VARCHAR(200),
                changed     BOOLEAN NOT NULL DEFAULT false
            )""");
        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS curriculum_releases (
                version       INTEGER PRIMARY KEY,
                title         VARCHAR(200) NOT NULL,
                notes         TEXT,
                content       TEXT NOT NULL,
                published_at  TIMESTAMP NOT NULL,
                published_by  VARCHAR(200)
            )""");
        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS curriculum_release_pushes (
                id         UUID PRIMARY KEY,
                version    INTEGER NOT NULL,
                school_id  UUID NOT NULL,
                pushed_at  TIMESTAMP NOT NULL,
                pushed_by  VARCHAR(200),
                ok         BOOLEAN NOT NULL,
                message    TEXT
            )""");
        jdbc.execute("CREATE INDEX IF NOT EXISTS idx_curriculum_release_pushes_school ON curriculum_release_pushes(school_id, pushed_at DESC)");
        tablesReady = true;
    }

    private String write(TemplateContent content) {
        try {
            return mapper.writeValueAsString(content);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not save the curriculum", e);
        }
    }

    private TemplateContent read(String json) {
        try {
            return mapper.readValue(json, TemplateContent.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored curriculum could not be read", e);
        }
    }

    private static LocalDateTime toLocal(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }
}

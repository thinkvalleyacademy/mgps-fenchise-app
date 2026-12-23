# mgps-agent: the MGPS AI assistant

An assistant that answers quick questions ("Which class had the lowest attendance last month?",
"When does school reopen?") from the school's own data, built step by step to learn the current AI stack:
Gemini, MCP and Google's Agent Development Kit (ADK).

## Ground rules

- **Free-tier Gemini.** Google may use free-tier requests to improve its products, so no child's or
  person's name, phone, address or medical detail is ever sent to the model. Names are swapped for
  placeholders before a request and put back afterwards (from step 3).
- **The key lives only in the server `.env`** as `GEMINI_API_KEY`. Never in git, the browser or chat.
- **Read-only.** The assistant can read what the signed-in person could see on screen, and nothing more.
  Anything that would change data comes back as a draft for a person to post.
- **Budget tracking from the start.** Every model call is counted: tokens, requests, rate-limit hits, and
  what the month would cost on the paid tier.

## Steps

| # | What | Where |
|---|------|-------|
| 1 | The agent loop by hand: Gemini calls two Python functions | `learn/01_function_calling.py` |
| 2 | MCP server in the Spring Boot backend with read-only school tools | `mgpsfren-backend/.../mcp` |
| 3 | ADK agent service + "Ask" box in the app, name swapping, usage tracking | `mgps-agent/agent` |
| 4 | Help text and curriculum in pgvector: answers from our own docs (RAG) | |
| 5 | MCP prompts, structured drafts, approval through elicitation | |
| 6 | Evaluations and tracing | |
| 7 | Guardrails: injection tests, caps | |
| 8 | MCP authorization (OAuth 2.1) so Claude Desktop / Gemini CLI can connect | |

## Running step 1 (on the server)

```bash
~/mgpsv2/ai-venv/bin/python mgps-agent/learn/01_function_calling.py "When does school reopen?"
```

It prints every turn: what the model asked for, what the function returned, and the tokens used.
Things to try:

- Ask something that needs both tools: "Which class had the lowest attendance last month, and when do we reopen?"
- Ask something no tool covers ("What's the weather?") and see how it refuses or answers.
- Make a tool description vaguer and see the model pick the wrong tool, or none.
- Set `GEMINI_MODEL` to another model (or a comma-separated list) and compare speed and tokens.
- Lesson already learned: a one-day calendar tool made the model call it six times in one turn; a range tool needs one call. Tool shape drives cost.
- Lesson from the model comparison (same question, same correct answer): gemini-3.8-flash took ~104 s with 504 output tokens (it "thinks" first); gemini-3.5-flash-lite took ~8 s with 116. Quick lookups want the light model; keep the bigger ones for harder questions.

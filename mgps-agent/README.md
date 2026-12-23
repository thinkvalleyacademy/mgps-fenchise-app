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

## Step 2: the MCP server in the backend

The backend now speaks MCP at `POST /api/mcp` (Streamable HTTP, protocol 2025-11-25), built with the
official MCP Java SDK. The code is in `mgpsfren-backend/src/main/java/com/mgps/mcp/`:
`SchoolTools.java` holds the tools, and `McpServerConfig.java` wires them up. Any MCP client can
connect with the same JWT the app uses: send `Authorization: Bearer <token>` and, for branch staff,
the usual `X-Tenant-Id`. Without a token the request is refused (403), like every other API path.

| Tool | Who sees it | What it returns |
|------|-------------|-----------------|
| `whoami` | everyone signed in | role, branch, today's date |
| `list_branches` | head office | branches this person may see (regional managers: their own only) |
| `closed_days` | everyone signed in | holidays and weekly offs in a date range |
| `attendance_summary` | admin, principal, head office | totals per class; names only for branch staff, never phones |
| `fee_summary` | admin, accountant, head office (not regional-limited roles outside their branches) | session totals per class; top 10 still due for branch staff |
| `admissions_summary` | admin, principal, head office | enquiries, admissions and leavers per month |
| `franchise_overview` | head office | one row per visible branch |

How the rules are enforced:

- **Tool list per role.** `tools/list` hides tools a role may not call, and `tools/call` checks the role again.
- **Branch scoping.** Branch staff always get their own branch. Head office must name a branch
  (`list_branches` gives the ids) that it is allowed to see.
- **Strict inputs.** Every schema has `additionalProperties: false`. Bad dates come back as a readable
  tool error the model can correct.
- **Read-only.** Every tool is marked `readOnlyHint` and none writes anything.
- **Same thread.** The tools run on the request thread (`immediateExecution`), so the signed-in user and
  the branch database are the same as for a normal API call.

Try it with the MCP Inspector (`npx @modelcontextprotocol/inspector`). Choose transport "Streamable HTTP",
URL `https://mgpsfren.thinkvalleysoftwares.in/api/mcp`, and add the Bearer header with a token from signing
in. Things to look at:

- the `initialize` reply: server info, the instructions, the capabilities
- how `tools/list` changes between a teacher's token and an admin's
- `structuredContent` (for programs) next to the text content (for the model)
- a head-office call without `schoolId`, and the error that tells the model what to do next

Lessons:

- An MCP tool is the same thing as a step 1 function. MCP adds discovery (`tools/list`), a schema, and
  a transport, so any client can use the tools, not only our own script.
- Authorization belongs in the server, not in the prompt. The model never decides which branch someone may see.
- Writing the tools turned up a real bug: calendar reads for head office went to the master database,
  so every day looked open to them. It is now fixed.

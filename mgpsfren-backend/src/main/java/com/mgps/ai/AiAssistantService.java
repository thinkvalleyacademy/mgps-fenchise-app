package com.mgps.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.headoffice.settings.HoSettingsService;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantContext;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * The AI assistant's gate (step 3): who may ask, the daily caps and the monthly budget, the name
 * swap, and the usage record. The agent service (mgps-agent) does the asking; it reaches the
 * school data only through the MCP tools, with the asker's own sign-in.
 */
@Service
public class AiAssistantService {

    private static final Logger log = LoggerFactory.getLogger(AiAssistantService.class);

    /** Parents and students wait for a later step (Hindi answers, their own child's tools). */
    static final Set<UserRole> NOT_YET = EnumSet.of(UserRole.PARENT, UserRole.STUDENT);
    static final int MAX_QUESTION = 500;
    static final int DEFAULT_PER_USER = 20;
    static final int DEFAULT_TOTAL = 300;
    /** Questions one person may ask in any minute: stops a stuck key or a script from burning the day's quota. */
    static final int PER_MINUTE = 5;

    public record Status(boolean available, String reason, long usedToday, int dailyLimit) {
    }

    /** A notice the assistant drafted: shown to the person, who can open it in Communication to check and post. */
    public record Draft(String kind, String audience, String title, String body, String titleHi, String bodyHi) {
    }

    public record Answer(String status, String answer, long usedToday, int dailyLimit, List<Draft> drafts) {
    }

    /** One suggested question for the Ask box (from the MCP prompts this person may use). */
    public record Suggestion(String name, String title, String question) {
    }

    private final HoSettingsService settings;
    private final AiUsageRepository usage;
    private final TenantExecutionService tenants;
    private final SchoolRepository schools;
    private final StudentRepository students;
    private final AppUserRepository users;
    private final ObjectMapper json;
    private final String agentUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public AiAssistantService(HoSettingsService settings, AiUsageRepository usage, TenantExecutionService tenants,
                              SchoolRepository schools, StudentRepository students, AppUserRepository users,
                              ObjectMapper json, @Value("${app.ai.agent-url:}") String agentUrl) {
        this.settings = settings;
        this.usage = usage;
        this.tenants = tenants;
        this.schools = schools;
        this.students = students;
        this.users = users;
        this.json = json;
        this.agentUrl = agentUrl == null ? "" : agentUrl.trim();
    }

    // ------------------------------------------------------------------ rules

    public Status status(AuthenticatedUser user) {
        Map<String, String> s = settings.all();
        String reason = refusal(user, s);
        int limit = whole(s.get("aiDailyPerUser"), DEFAULT_PER_USER);
        long used = reason == null ? tenants.inMaster(() -> usage.countAskedBy(user.getUserId(), today())) : 0;
        return new Status(reason == null, reason, used, limit);
    }

    /** Why this person can't ask at all, or null when they can. */
    String refusal(AuthenticatedUser user, Map<String, String> s) {
        if (agentUrl.isEmpty()) return "The assistant is not set up on this server.";
        if (!"true".equals(s.get("aiEnabled"))) return "Head office has not turned the assistant on.";
        if (user.getRoles().stream().allMatch(NOT_YET::contains)) return "The assistant is for school staff for now.";
        if (user.getSchoolId() != null && !branches(s.get("aiBranches")).contains(user.getSchoolId()))
            return "Head office has not turned the assistant on for this branch.";
        return null;
    }

    /** Why this question can't be asked now (a cap or the budget), or null. */
    String capReached(AuthenticatedUser user, Map<String, String> s) {
        int perUser = whole(s.get("aiDailyPerUser"), DEFAULT_PER_USER);
        int total = whole(s.get("aiDailyTotal"), DEFAULT_TOTAL);
        return tenants.inMaster(() -> {
            if (usage.countAskedBy(user.getUserId(), LocalDateTime.now().minusMinutes(1)) >= PER_MINUTE)
                return "That's " + PER_MINUTE + " questions in a minute. Wait a moment, then ask again.";
            if (usage.countAskedBy(user.getUserId(), today()) >= perUser)
                return "You have asked " + perUser + " questions today, the daily limit. It resets at midnight.";
            if (usage.countAsked(today()) >= total)
                return "The assistant has answered its " + total + " questions for today. It resets at midnight.";
            BigDecimal budget = decimal(s.get("aiMonthlyBudgetUsd"));
            if (budget != null) {
                BigDecimal spent = cost(usage.findByCreatedAtGreaterThanEqual(monthStart()), s);
                if (spent != null && spent.compareTo(budget) >= 0)
                    return "The assistant has reached this month's budget. Head office can raise it in Settings.";
            }
            return null;
        });
    }

    // ------------------------------------------------------------------ asking

    public Answer ask(AuthenticatedUser user, String question, String authorization) {
        String q = question == null ? "" : question.trim();
        if (q.isEmpty()) throw new BusinessLogicException("Type a question first.");
        if (q.length() > MAX_QUESTION) throw new BusinessLogicException("Keep the question under " + MAX_QUESTION + " characters.");
        Map<String, String> s = settings.all();
        String refused = refusal(user, s);
        if (refused != null) throw new BusinessLogicException(refused);
        int limit = whole(s.get("aiDailyPerUser"), DEFAULT_PER_USER);
        String capped = capReached(user, s);
        if (capped != null) {
            record(user, AiUsage.Status.CAPPED, null);
            throw new BusinessLogicException(capped);
        }

        NameShield.Result shielded = NameShield.shield(q, namesFor(user));
        long started = System.currentTimeMillis();
        AiUsage row = new AiUsage();
        String status = "ERROR";
        String answer = "The assistant had a problem. Please try again.";
        List<Draft> drafts = new ArrayList<>();
        try {
            Map<String, Object> body = Map.of("question", shielded.text(), "names", shielded.pairs());
            HttpRequest req = HttpRequest.newBuilder(URI.create(agentUrl + "/ask"))
                .timeout(Duration.ofSeconds(90))
                .header("Content-Type", "application/json")
                .header("Authorization", authorization)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200) {
                JsonNode out = json.readTree(res.body());
                status = out.path("status").asText("ERROR");
                answer = out.path("answer").asText(answer);
                for (JsonNode d : out.path("drafts")) {
                    if (drafts.size() >= 3) break;
                    drafts.add(new Draft("notice", clip(d.path("audience").asText(""), 20), clip(d.path("title").asText(""), 150),
                        clip(d.path("body").asText(""), 3000), clip(d.path("titleHi").asText(""), 150), clip(d.path("bodyHi").asText(""), 3000)));
                }
                JsonNode u = out.path("usage");
                row.model = u.path("model").asText(null);
                row.modelCalls = u.path("modelCalls").asInt();
                row.toolCalls = u.path("toolCalls").asInt();
                row.inputTokens = u.path("inputTokens").asLong();
                row.outputTokens = u.path("outputTokens").asLong();
                row.thinkingTokens = u.path("thinkingTokens").asLong();
                row.busyRetries = u.path("busyRetries").asInt();
                List<String> guards = new ArrayList<>();
                u.path("guards").forEach(g -> guards.add(g.asText()));
                row.guardActions = guards.isEmpty() ? null : clip(String.join(",", guards), 80);
            } else {
                log.warn("AI agent answered HTTP {}", res.statusCode());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("AI agent unreachable: {}", e.getClass().getSimpleName());
            answer = "The assistant is not reachable right now. Please try again later.";
        }
        row.namesHidden = shielded.pairs().size();
        row.durationMs = System.currentTimeMillis() - started;
        AiUsage.Status st = switch (status) {
            case "OK" -> AiUsage.Status.OK;
            case "BUSY" -> AiUsage.Status.BUSY;
            case "TIMEOUT" -> AiUsage.Status.TIMEOUT;
            default -> AiUsage.Status.ERROR;
        };
        record(user, st, row);
        long used = tenants.inMaster(() -> usage.countAskedBy(user.getUserId(), today()));
        return new Answer(st.name(), answer, used, limit, st == AiUsage.Status.OK ? drafts : List.of());
    }

    private void record(AuthenticatedUser user, AiUsage.Status status, AiUsage row) {
        AiUsage r = row == null ? new AiUsage() : row;
        r.status = status;
        r.userId = user.getUserId();
        r.schoolId = user.getSchoolId();
        r.role = user.getRole() == null ? null : user.getRole().name();
        try {
            tenants.inMaster(() -> usage.save(r));
        } catch (RuntimeException e) {
            log.error("Could not record AI usage: {}", e.getMessage());
        }
    }

    /** The branch's children (and their parents) and staff: the names to keep out of the question. */
    List<NameShield.Name> namesFor(AuthenticatedUser user) {
        UUID schoolId = user.getSchoolId();
        if (schoolId == null) return List.of();
        List<NameShield.Name> names = new ArrayList<>();
        try {
            if (TenantContext.isSet()) {
                for (Object[] r : students.namesForAssistant(schoolId)) {
                    names.addAll(NameShield.forChild((String) r[0], (String) r[1]));
                    if (r[2] instanceof String parent && !parent.isBlank()) names.add(new NameShield.Name(parent, false));
                }
            }
            for (AppUser u : tenants.inMaster(() -> users.findBySchoolId(schoolId))) {
                String full = ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim();
                if (!full.isEmpty()) names.add(new NameShield.Name(full, false));
            }
        } catch (RuntimeException e) {
            // Better to refuse than to send a name by mistake.
            log.error("Could not load names for the assistant: {}", e.getMessage());
            throw new BusinessLogicException("The assistant could not check the question. Please try again.");
        }
        return names;
    }

    // ------------------------------------------------------------------ usage for head office

    public Map<String, Object> usageReport() {
        Map<String, String> s = settings.all();
        LocalDate today = LocalDate.now();
        LocalDateTime from = today.minusDays(29).atStartOfDay();
        if (monthStart().isBefore(from)) from = monthStart();
        LocalDateTime since = from;
        List<AiUsage> rows = tenants.inMaster(() -> usage.findByCreatedAtGreaterThanEqual(since));
        Map<UUID, String> branchNames = new HashMap<>();
        tenants.inMaster(() -> schools.findAll().forEach((School b) -> branchNames.put(b.getId(), b.getName())));

        List<AiUsage> todayRows = rows.stream().filter(r -> !r.createdAt.isBefore(today())).toList();
        List<AiUsage> monthRows = rows.stream().filter(r -> !r.createdAt.isBefore(monthStart())).toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", totals(todayRows, s));
        out.put("month", totals(monthRows, s));
        List<Map<String, Object>> days = new ArrayList<>();
        for (int i = 29; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            List<AiUsage> dayRows = rows.stream().filter(r -> r.createdAt.toLocalDate().equals(d)).toList();
            days.add(Map.of("date", d.toString(), "questions", asked(dayRows),
                "tokens", dayRows.stream().mapToLong(r -> r.inputTokens + r.outputTokens + r.thinkingTokens).sum()));
        }
        out.put("days", days);
        Map<String, Long> perBranch = new TreeMap<>();
        for (AiUsage r : monthRows) {
            if (r.status == AiUsage.Status.CAPPED) continue;
            perBranch.merge(r.schoolId == null ? "Head office" : branchNames.getOrDefault(r.schoolId, "Branch"), 1L, Long::sum);
        }
        out.put("branches", perBranch.entrySet().stream().map(e -> Map.of("branch", e.getKey(), "questions", e.getValue())).toList());
        out.put("limits", Map.of("perUser", whole(s.get("aiDailyPerUser"), DEFAULT_PER_USER), "total", whole(s.get("aiDailyTotal"), DEFAULT_TOTAL)));
        out.put("pricesSet", decimal(s.get("aiPriceInputUsdPerM")) != null && decimal(s.get("aiPriceOutputUsdPerM")) != null);
        out.put("agentConfigured", !agentUrl.isEmpty());
        return out;
    }

    private Map<String, Object> totals(List<AiUsage> rows, Map<String, String> s) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("questions", asked(rows));
        t.put("answered", rows.stream().filter(r -> r.status == AiUsage.Status.OK).count());
        t.put("busy", rows.stream().filter(r -> r.status == AiUsage.Status.BUSY).count());
        t.put("failed", rows.stream().filter(r -> r.status == AiUsage.Status.ERROR || r.status == AiUsage.Status.TIMEOUT).count());
        t.put("capped", rows.stream().filter(r -> r.status == AiUsage.Status.CAPPED).count());
        t.put("modelCalls", rows.stream().mapToLong(r -> r.modelCalls).sum());
        t.put("inputTokens", rows.stream().mapToLong(r -> r.inputTokens).sum());
        t.put("outputTokens", rows.stream().mapToLong(r -> r.outputTokens + r.thinkingTokens).sum());
        t.put("namesHidden", rows.stream().mapToLong(r -> r.namesHidden).sum());
        t.put("guarded", rows.stream().filter(r -> r.guardActions != null).count());
        BigDecimal c = cost(rows, s);
        t.put("estimatedUsd", c == null ? null : c.setScale(4, RoundingMode.HALF_UP));
        return t;
    }

    private static long asked(List<AiUsage> rows) {
        return rows.stream().filter(r -> r.status != AiUsage.Status.CAPPED).count();
    }

    /** What these questions would cost on the paid tier (thinking is billed as output), or null without prices. */
    static BigDecimal cost(List<AiUsage> rows, Map<String, String> s) {
        BigDecimal in = decimal(s.get("aiPriceInputUsdPerM"));
        BigDecimal out = decimal(s.get("aiPriceOutputUsdPerM"));
        if (in == null || out == null) return null;
        long inTokens = rows.stream().mapToLong(r -> r.inputTokens).sum();
        long outTokens = rows.stream().mapToLong(r -> r.outputTokens + r.thinkingTokens).sum();
        return in.multiply(BigDecimal.valueOf(inTokens)).add(out.multiply(BigDecimal.valueOf(outTokens)))
            .divide(BigDecimal.valueOf(1_000_000), 6, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ helpers

    /** The branches head office turned the assistant on for (also the branches outside AI apps may connect from). */
    public static Set<UUID> branchesOf(String csv) {
        return branches(csv);
    }

    static Set<UUID> branches(String csv) {
        Set<UUID> out = new HashSet<>();
        if (csv == null) return out;
        for (String part : csv.split(",")) {
            try {
                if (!part.isBlank()) out.add(UUID.fromString(part.trim()));
            } catch (IllegalArgumentException ignored) {
                // skipped: settings validation keeps these well-formed
            }
        }
        return out;
    }

    private static String clip(String v, int max) {
        return v == null ? "" : v.length() > max ? v.substring(0, max) : v;
    }

    static int whole(String v, int fallback) {
        try {
            return v == null || v.isBlank() ? fallback : Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static BigDecimal decimal(String v) {
        try {
            return v == null || v.isBlank() ? null : new BigDecimal(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDateTime today() {
        return LocalDate.now().atStartOfDay();
    }

    private static LocalDateTime monthStart() {
        return LocalDate.now().withDayOfMonth(1).atStartOfDay();
    }
}

package com.mgps.ai;

import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class AiAssistantRulesTest {

    private static final UUID SON = UUID.randomUUID();
    private static final UUID PRA = UUID.randomUUID();

    private static AuthenticatedUser user(UserRole role, UUID school) {
        AppUser u = new AppUser();
        u.setId(UUID.randomUUID());
        u.setEmail("x@example.com");
        u.setPasswordHash("x");
        u.setRole(role);
        u.setSchoolId(school);
        u.setStatus(UserStatus.ACTIVE);
        return new AuthenticatedUser(u, List.of());
    }

    private static AiAssistantService service(String agentUrl) {
        return new AiAssistantService(null, null, null, null, null, null, null, agentUrl);
    }

    private static Map<String, String> on(String branches) {
        Map<String, String> s = new HashMap<>();
        s.put("aiEnabled", "true");
        s.put("aiBranches", branches);
        return s;
    }

    @Test
    void offUntilHeadOfficeTurnsItOnAndTheServerHasAnAgent() {
        AuthenticatedUser admin = user(UserRole.SCHOOL_ADMIN, SON);
        assertEquals("The assistant is not set up on this server.", service("").refusal(admin, on(SON.toString())));
        assertEquals("Head office has not turned the assistant on.", service("http://agent:8000").refusal(admin, Map.of()));
        assertNull(service("http://agent:8000").refusal(admin, on(SON.toString())));
    }

    @Test
    void onlyForTheBranchesListed() {
        AiAssistantService s = service("http://agent:8000");
        assertNull(s.refusal(user(UserRole.TEACHER, SON), on(SON + "," + PRA)));
        assertEquals("Head office has not turned the assistant on for this branch.", s.refusal(user(UserRole.TEACHER, SON), on(PRA.toString())));
        assertEquals("Head office has not turned the assistant on for this branch.", s.refusal(user(UserRole.TEACHER, SON), on(null)));
        // Head office works from no branch: on as soon as the assistant is on.
        assertNull(s.refusal(user(UserRole.HO_READONLY, null), on(null)));
    }

    @Test
    void parentsAndStudentsWaitForALaterStep() {
        AiAssistantService s = service("http://agent:8000");
        assertEquals("The assistant is for school staff for now.", s.refusal(user(UserRole.PARENT, SON), on(SON.toString())));
        assertEquals("The assistant is for school staff for now.", s.refusal(user(UserRole.STUDENT, SON), on(SON.toString())));
    }

    @Test
    void paidTierEstimateCountsThinkingAsOutput() {
        AiUsage a = new AiUsage();
        a.inputTokens = 600_000;
        a.outputTokens = 100_000;
        a.thinkingTokens = 100_000;
        Map<String, String> prices = Map.of("aiPriceInputUsdPerM", "0.10", "aiPriceOutputUsdPerM", "0.40");
        // 0.6 M × $0.10 + 0.2 M × $0.40 = $0.06 + $0.08
        assertEquals(0, new BigDecimal("0.14").compareTo(AiAssistantService.cost(List.of(a), prices)));
        assertNull(AiAssistantService.cost(List.of(a), Map.of()), "no prices, no estimate");
    }

    @Test
    void settingsParseForgivingly() {
        assertEquals(20, AiAssistantService.whole(null, 20));
        assertEquals(20, AiAssistantService.whole("x", 20));
        assertEquals(5, AiAssistantService.whole(" 5 ", 20));
        assertEquals(Set.of(SON, PRA), AiAssistantService.branches(SON + ", " + PRA + ",bad"));
    }
}

package com.mgps.headoffice.branch;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.school.service.SchoolAccessGate;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.dto.UserDtos.UserProfile;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import com.mgps.user.service.JwtService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Head office's read-only support view of a branch (#40). A super admin gives a reason and a length; the session is
 * kept, the branch's admins are told, and the short-lived token it issues can only read. Ending the session, or its
 * time running out, stops the token at once: every request checks the session.
 */
@Service
public class SupportSessionService {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final SupportSessionRepository sessions;
    private final SchoolRepository schools;
    private final AppUserRepository users;
    private final TenantExecutionService tenants;
    private final JwtService jwt;
    private final ActivityLogService activityLog;
    private final JdbcTemplate jdbc;
    @Autowired(required = false) private SchoolAccessGate accessGate;
    @Autowired(required = false) private NotificationService notifications;

    public SupportSessionService(SupportSessionRepository sessions, SchoolRepository schools, AppUserRepository users,
                                 TenantExecutionService tenants, JwtService jwt, ActivityLogService activityLog, JdbcTemplate jdbc) {
        this.sessions = sessions;
        this.schools = schools;
        this.users = users;
        this.tenants = tenants;
        this.jwt = jwt;
        this.activityLog = activityLog;
        this.jdbc = jdbc;
    }

    static LocalDateTime now() { return LocalDateTime.now(IST); }

    private static AuthenticatedUser caller() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser u)) throw new AccessDeniedException("Sign in first");
        return u;
    }

    public Map<String, Object> start(UUID schoolId, String reason, Integer minutes, HttpServletRequest request) {
        AuthenticatedUser me = caller();
        if (!me.hasRole(UserRole.SUPER_ADMIN)) throw new AccessDeniedException("Only a super admin can open a support view");
        String why = SupportRules.check(reason, minutes);
        School school = tenants.inMaster(() -> schools.findById(schoolId)).orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
        if (accessGate != null && !accessGate.isOpen(schoolId)) throw new BusinessLogicException("This branch is suspended or closed; its data can't be opened");
        AppUser actor = tenants.inMaster(() -> users.findById(me.getUserId())).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        String actorName = (Objects.toString(actor.getFirstName(), "") + " " + Objects.toString(actor.getLastName(), "")).trim();
        LocalDateTime now = now();

        SupportSession s = tenants.inMaster(() -> {
            for (SupportSession open : sessions.findByUserIdAndEndedAtIsNull(me.getUserId())) {
                open.setEndedAt(now);
                open.setEndReason("REPLACED");
                sessions.save(open);
            }
            SupportSession n = new SupportSession();
            n.setId(UUID.randomUUID());
            n.setSchoolId(schoolId);
            n.setSchoolName(school.getName());
            n.setUserId(me.getUserId());
            n.setUserEmail(actor.getEmail());
            n.setUserName(actorName.isEmpty() ? actor.getEmail() : actorName);
            n.setReason(why);
            n.setMinutes(minutes);
            n.setStartedAt(now);
            n.setExpiresAt(now.plusMinutes(minutes));
            n.setIp(clip(clientIp(request), 64));
            n.setUserAgent(clip(request == null ? null : request.getHeader("User-Agent"), 200));
            return sessions.save(n);
        });

        Map<String, Object> details = Map.of("reason", why, "minutes", minutes, "sessionId", s.getId().toString());
        tenants.inMaster(() -> activityLog.record(schoolId, me.getUserId(), actor.getEmail(), "SUPPORT_VIEW_STARTED", "SUPPORT_SESSION", s.getId(), details));
        tenants.inTenant(school, () -> {
            activityLog.record(schoolId, me.getUserId(), actor.getEmail(), "SUPPORT_VIEW_STARTED", "SUPPORT_SESSION", s.getId(), details);
            if (notifications != null) {
                List<UUID> admins = jdbc.queryForList("""
                    SELECT id FROM app_users WHERE school_id = ? AND status = 'ACTIVE'
                      AND (role IN ('SCHOOL_ADMIN', 'PRINCIPAL') OR additional_roles LIKE '%PRINCIPAL%')""", UUID.class, schoolId);
                for (UUID a : admins) {
                    try {
                        notifications.notify(new NotificationMessage(schoolId, a, "Head office support view opened",
                            s.getUserName() + " from head office opened a read-only view of your branch for " + minutes + " minutes. Reason: " + why,
                            "SUPPORT", null));
                    } catch (RuntimeException ignored) { }
                }
            }
        });

        long ms = minutes * 60_000L;
        String token = jwt.generateSupportToken(actor.getEmail(), me.getUserId(), schoolId, s.getId(), ms);
        UserProfile profile = new UserProfile();
        profile.setUserId(me.getUserId());
        profile.setSchoolId(schoolId);
        profile.setFirstName("Head office");
        profile.setLastName("(support view)");
        profile.setEmail(actor.getEmail());
        profile.setRole(UserRole.SCHOOL_ADMIN);
        profile.setRoles(List.of(UserRole.SCHOOL_ADMIN));
        profile.setAdditionalRoles(List.of());
        profile.setStatus(UserStatus.ACTIVE);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("session", view(s));
        out.put("accessToken", token);
        out.put("expiresIn", ms);
        out.put("profile", profile);
        return out;
    }

    public Map<String, Object> end(UUID id) {
        AuthenticatedUser me = caller();
        SupportSession s = tenants.inMaster(() -> sessions.findById(id)).orElseThrow(() -> new ResourceNotFoundException("Support session not found"));
        if (!s.getUserId().equals(me.getUserId()) && !me.hasRole(UserRole.SUPER_ADMIN)) throw new AccessDeniedException("Not your session");
        if (s.getEndedAt() != null) return view(s);
        LocalDateTime now = now();
        s.setEndedAt(now.isAfter(s.getExpiresAt()) ? s.getExpiresAt() : now);
        s.setEndReason(now.isAfter(s.getExpiresAt()) ? "EXPIRED" : "ENDED");
        SupportSession saved = tenants.inMaster(() -> sessions.save(s));
        Map<String, Object> details = Map.of("requests", saved.getRequests(), "blockedWrites", saved.getBlockedWrites(), "sessionId", saved.getId().toString());
        tenants.inMaster(() -> activityLog.record(s.getSchoolId(), me.getUserId(), s.getUserEmail(), "SUPPORT_VIEW_ENDED", "SUPPORT_SESSION", s.getId(), details));
        tenants.inMaster(() -> schools.findById(s.getSchoolId())).ifPresent(school ->
            tenants.inTenant(school, () -> activityLog.record(s.getSchoolId(), me.getUserId(), s.getUserEmail(), "SUPPORT_VIEW_ENDED", "SUPPORT_SESSION", s.getId(), details)));
        return view(saved);
    }

    public List<Map<String, Object>> history(UUID schoolId) {
        return tenants.inMaster(() -> sessions.findTop20BySchoolIdOrderByStartedAtDesc(schoolId)).stream().map(this::view).toList();
    }

    /**
     * Called for every request made with a support token: the session if it is still running, after counting the
     * request. A write is counted as blocked; the caller refuses it.
     */
    public Optional<SupportSession> touch(UUID id, String path, boolean read) {
        return tenants.inMaster(() -> {
            SupportSession s = sessions.findById(id).orElse(null);
            if (s == null) return Optional.<SupportSession>empty();
            LocalDateTime now = now();
            if (!SupportRules.active(s.getEndedAt(), s.getExpiresAt(), now)) {
                if (s.getEndedAt() == null) { s.setEndedAt(s.getExpiresAt()); s.setEndReason("EXPIRED"); sessions.save(s); }
                return Optional.<SupportSession>empty();
            }
            if (read) s.setRequests(s.getRequests() + 1); else s.setBlockedWrites(s.getBlockedWrites() + 1);
            s.setLastSeenAt(now);
            s.setLastPath(clip(path, 200));
            return Optional.of(sessions.save(s));
        });
    }

    Map<String, Object> view(SupportSession s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("schoolId", s.getSchoolId());
        m.put("schoolName", s.getSchoolName());
        m.put("userName", s.getUserName());
        m.put("reason", s.getReason());
        m.put("minutes", s.getMinutes());
        m.put("startedAt", at(s.getStartedAt()));
        m.put("expiresAt", at(s.getExpiresAt()));
        m.put("endedAt", at(s.getEndedAt()));
        m.put("endReason", s.getEndReason());
        m.put("active", SupportRules.active(s.getEndedAt(), s.getExpiresAt(), now()));
        m.put("requests", s.getRequests());
        m.put("blockedWrites", s.getBlockedWrites());
        m.put("lastSeenAt", at(s.getLastSeenAt()));
        return m;
    }

    /** Times carry their offset, so a browser in any time zone reads them right. */
    private static java.time.OffsetDateTime at(LocalDateTime t) {
        return t == null ? null : t.atZone(IST).toOffsetDateTime();
    }

    private static String clientIp(HttpServletRequest r) {
        if (r == null) return null;
        String cf = r.getHeader("CF-Connecting-IP");
        if (cf != null && !cf.isBlank()) return cf.trim();
        String fwd = r.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) return fwd.split(",")[0].trim();
        return r.getRemoteAddr();
    }

    private static String clip(String s, int max) {
        return s == null ? null : s.length() <= max ? s : s.substring(0, max);
    }
}

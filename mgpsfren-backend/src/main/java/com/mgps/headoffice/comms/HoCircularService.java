package com.mgps.headoffice.comms;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.entity.Announcement;
import com.mgps.communication.repository.AnnouncementRepository;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.headoffice.HeadOfficeAccess;
import com.mgps.school.entity.School;
import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Head-office circulars (#41). The super admin writes one circular and picks the branches; each branch gets it as a
 * notice on its board for the chosen audience, with an inbox copy for each person, so the branch's own read counts
 * apply. Branch admins see every circular and can acknowledge it; head office sees, per branch, that it arrived,
 * how many have read it and who acknowledged it.
 */
@Service
public class HoCircularService {
    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    static final ZoneOffset IST_OFFSET = ZoneOffset.ofHoursMinutes(5, 30);
    static final String BOARD_LINK = "/communication/board";
    static final String BRANCH_LINK = "/communication/head-office";

    private final HoCircularRepository circulars;
    private final HoCircularBranchRepository copies;
    private final SchoolRepository schools;
    private final AppUserRepository users;
    private final AnnouncementRepository announcements;
    private final TenantExecutionService tenants;
    private final HeadOfficeAccess access;
    private final ActivityLogService activityLog;
    private final JdbcTemplate jdbc;
    @Autowired(required = false) private NotificationService notifications;

    public HoCircularService(HoCircularRepository circulars, HoCircularBranchRepository copies, SchoolRepository schools,
                             AppUserRepository users, AnnouncementRepository announcements, TenantExecutionService tenants,
                             HeadOfficeAccess access, ActivityLogService activityLog, JdbcTemplate jdbc) {
        this.circulars = circulars;
        this.copies = copies;
        this.schools = schools;
        this.users = users;
        this.announcements = announcements;
        this.tenants = tenants;
        this.access = access;
        this.activityLog = activityLog;
        this.jdbc = jdbc;
    }

    static LocalDateTime now() { return LocalDateTime.now(IST); }
    static OffsetDateTime at(LocalDateTime t) { return t == null ? null : t.atOffset(IST_OFFSET); }

    static AuthenticatedUser caller() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser u)) throw new AccessDeniedException("Sign in first");
        return u;
    }

    static boolean branchAdmin(AuthenticatedUser u) {
        return u.hasRole(UserRole.SCHOOL_ADMIN) || u.hasRole(UserRole.PRINCIPAL);
    }

    static String clip(String s, int max) { return s == null ? null : s.length() <= max ? s : s.substring(0, max); }

    static String nameOf(AppUser u) {
        String n = (Objects.toString(u.getFirstName(), "") + " " + Objects.toString(u.getLastName(), "")).trim();
        return n.isEmpty() ? u.getEmail() : n;
    }

    public record Send(String title, String body, String titleHi, String bodyHi, String category, String audience,
                       Boolean needsAck, List<UUID> schoolIds) {}

    /** The branches a circular may go to: open ones, all of them unless some are named. */
    List<School> targets(List<UUID> wanted) {
        List<School> open = tenants.inMaster(() -> schools.findAll()).stream()
            .filter(s -> s.getStatus() == SchoolStatus.ACTIVE)
            .sorted(Comparator.comparing(School::getName, String.CASE_INSENSITIVE_ORDER))
            .toList();
        if (wanted == null || wanted.isEmpty()) return open;
        Set<UUID> ids = new LinkedHashSet<>(wanted);
        List<School> picked = open.stream().filter(s -> ids.contains(s.getId())).toList();
        if (picked.size() != ids.size()) throw new BusinessLogicException("One of the chosen branches is closed or doesn't exist.");
        return picked;
    }

    public Map<String, Object> send(Send req) {
        AuthenticatedUser me = caller();
        if (!me.hasRole(UserRole.SUPER_ADMIN)) throw new AccessDeniedException("Only the super admin sends circulars");
        String title = HoCommsRules.title(req.title(), "circular");
        String body = HoCommsRules.body(req.body(), "circular");
        String category = HoCommsRules.oneOf(req.category(), HoCommsRules.CATEGORIES, "CIRCULAR", "category");
        String audience = HoCommsRules.oneOf(req.audience(), HoCommsRules.AUDIENCES, "BRANCH_ADMINS", "audience");
        List<School> branches = targets(req.schoolIds());
        if (branches.isEmpty()) throw new BusinessLogicException("There are no open branches to send to.");
        AppUser actor = tenants.inMaster(() -> users.findById(me.getUserId())).orElseThrow(() -> new ResourceNotFoundException("User not found"));

        HoCircular c = new HoCircular();
        c.id = UUID.randomUUID();
        c.title = title;
        c.body = body;
        c.titleHi = clip(blankToNull(req.titleHi()), HoCommsRules.TITLE_MAX);
        c.bodyHi = clip(blankToNull(req.bodyHi()), HoCommsRules.BODY_MAX);
        c.category = category;
        c.audience = audience;
        c.needsAck = Boolean.TRUE.equals(req.needsAck());
        c.createdBy = me.getUserId();
        c.createdByName = nameOf(actor);
        c.createdAt = now();
        tenants.inMaster(() -> circulars.save(c));

        for (School school : branches) {
            HoCircularBranch b = new HoCircularBranch();
            b.id = UUID.randomUUID();
            b.circularId = c.id;
            b.schoolId = school.getId();
            b.schoolName = school.getName();
            try {
                Announcement a = tenants.inTenant(school, () -> post(c, school));
                b.announcementId = a.getId();
                b.recipients = tenants.inTenant(school, () -> notifyBranch(c, school, a.getId(), actor));
                b.deliveredAt = now();
            } catch (RuntimeException e) {
                b.error = clip(Objects.toString(e.getMessage(), e.getClass().getSimpleName()), 300);
            }
            tenants.inMaster(() -> copies.save(b));
            Map<String, Object> details = Map.of("title", title, "category", category, "audience", audience,
                "delivered", b.deliveredAt != null);
            try {
                tenants.inMaster(() -> activityLog.record(school.getId(), me.getUserId(), actor.getEmail(), "HO_CIRCULAR_SENT", "HO_CIRCULAR", c.id, details));
            } catch (RuntimeException ignored) { }
        }
        return detail(c.id);
    }

    private Announcement post(HoCircular c, School school) {
        Announcement a = new Announcement(UUID.randomUUID(), school.getId(), prefix(c) + c.title, c.body,
            HoCommsRules.boardAudience(c.audience), null, c.createdBy, null);
        a.setTitleHi(c.titleHi == null ? null : prefix(c) + c.titleHi);
        a.setBodyHi(c.bodyHi);
        a.setPinned("URGENT".equals(c.category));
        a.setPublished(true);
        a.setHoCircularId(c.id);
        return announcements.save(a);
    }

    static String prefix(HoCircular c) {
        return switch (c.category) {
            case "URGENT" -> "Urgent: ";
            case "POLICY" -> "Policy: ";
            default -> "";
        };
    }

    /** One inbox copy per person the circular is for; admins also get a personal note when it needs acknowledging. */
    private int notifyBranch(HoCircular c, School school, UUID announcementId, AppUser actor) {
        record Person(UUID id, UserRole role, String extra) {}
        List<Person> people = jdbc.query("SELECT id, role, additional_roles FROM app_users WHERE school_id = ? AND status = 'ACTIVE'",
            (rs, i) -> new Person(rs.getObject(1, UUID.class), role(rs.getString(2)), rs.getString(3)), school.getId());
        int sent = 0;
        String snippet = c.body.length() > 180 ? c.body.substring(0, 177) + "…" : c.body;
        for (Person p : people) {
            if (!HoCommsRules.addressed(c.audience, p.role(), p.extra())) continue;
            sent++;
            if (notifications == null) continue;
            try {
                notifications.notify(new NotificationMessage(school.getId(), p.id(), "Head office: " + c.title, snippet,
                    "ANNOUNCEMENT", BOARD_LINK, announcementId));
                boolean admin = p.role() == UserRole.SCHOOL_ADMIN || p.role() == UserRole.PRINCIPAL
                    || (p.extra() != null && p.extra().contains("PRINCIPAL"));
                if (admin && c.needsAck) {
                    notifications.notify(new NotificationMessage(school.getId(), p.id(), "Please acknowledge: " + c.title,
                        "Head office asks each branch to confirm it has read this circular.", "HEAD_OFFICE", BRANCH_LINK));
                }
            } catch (RuntimeException ignored) { }
        }
        activityLog.record(school.getId(), actor.getId(), actor.getEmail(), "HO_CIRCULAR_RECEIVED", "ANNOUNCEMENT", announcementId,
            Map.of("title", c.title, "recipients", sent));
        return sent;
    }

    private static UserRole role(String s) {
        try { return s == null ? null : UserRole.valueOf(s); } catch (IllegalArgumentException e) { return null; }
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    // ------------------------------------------------------------------ head office reads

    private boolean visible(HoCircularBranch b) { return access.canSee(b.schoolId); }

    public List<Map<String, Object>> list() {
        List<HoCircular> all = tenants.inMaster(() -> circulars.findAll());
        Map<UUID, List<HoCircularBranch>> byCircular = new HashMap<>();
        for (HoCircularBranch b : tenants.inMaster(() -> copies.findAll())) {
            if (visible(b)) byCircular.computeIfAbsent(b.circularId, k -> new ArrayList<>()).add(b);
        }
        return all.stream()
            .filter(c -> byCircular.containsKey(c.id))
            .sorted(Comparator.comparing((HoCircular c) -> c.createdAt).reversed())
            .limit(200)
            .map(c -> summary(c, byCircular.get(c.id)))
            .toList();
    }

    private Map<String, Object> summary(HoCircular c, List<HoCircularBranch> branches) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.id);
        m.put("title", c.title);
        m.put("body", c.body);
        m.put("titleHi", c.titleHi);
        m.put("bodyHi", c.bodyHi);
        m.put("category", c.category);
        m.put("audience", c.audience);
        m.put("needsAck", c.needsAck);
        m.put("createdByName", c.createdByName);
        m.put("createdAt", at(c.createdAt));
        m.put("branches", branches.size());
        m.put("delivered", branches.stream().filter(b -> b.deliveredAt != null).count());
        m.put("failed", branches.stream().filter(b -> b.error != null).count());
        m.put("acknowledged", branches.stream().filter(b -> b.acknowledgedAt != null).count());
        m.put("recipients", branches.stream().mapToInt(b -> b.recipients).sum());
        return m;
    }

    /** The circular and each visible branch's copy, with how many there have opened it. */
    public Map<String, Object> detail(UUID id) {
        HoCircular c = tenants.inMaster(() -> circulars.findById(id)).orElseThrow(() -> new ResourceNotFoundException("Circular not found"));
        List<HoCircularBranch> branches = tenants.inMaster(() -> copies.findByCircularId(id)).stream()
            .filter(this::visible)
            .sorted(Comparator.comparing(b -> Objects.toString(b.schoolName, ""), String.CASE_INSENSITIVE_ORDER))
            .toList();
        if (branches.isEmpty()) throw new ResourceNotFoundException("Circular not found");
        Map<UUID, School> bySchool = new HashMap<>();
        tenants.inMaster(() -> schools.findAll()).forEach(s -> bySchool.put(s.getId(), s));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (HoCircularBranch b : branches) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("schoolId", b.schoolId);
            r.put("schoolName", b.schoolName);
            r.put("recipients", b.recipients);
            r.put("deliveredAt", at(b.deliveredAt));
            r.put("error", b.error);
            r.put("acknowledgedAt", at(b.acknowledgedAt));
            r.put("acknowledgedByName", b.acknowledgedByName);
            Integer read = null;
            School s = bySchool.get(b.schoolId);
            if (b.announcementId != null && s != null) {
                try {
                    read = tenants.inTenant(s, () -> jdbc.queryForObject(
                        "SELECT count(*) FROM notifications WHERE announcement_id = ? AND is_read", Integer.class, b.announcementId));
                } catch (RuntimeException ignored) { }
            }
            r.put("read", read);
            rows.add(r);
        }
        Map<String, Object> out = summary(c, branches);
        out.put("rows", rows);
        return out;
    }

    // ------------------------------------------------------------------ branch side

    /** Every circular sent to the caller's branch, newest first. For the branch's admins and principals. */
    public List<Map<String, Object>> forMyBranch() {
        AuthenticatedUser me = caller();
        if (!branchAdmin(me) || me.getSchoolId() == null) throw new AccessDeniedException("For the branch admin and principal");
        UUID school = me.getSchoolId();
        List<HoCircularBranch> mine = tenants.inMaster(() -> copies.findBySchoolId(school)).stream()
            .filter(b -> b.deliveredAt != null).toList();
        Map<UUID, HoCircular> byId = new HashMap<>();
        tenants.inMaster(() -> circulars.findAllById(mine.stream().map(b -> b.circularId).toList())).forEach(c -> byId.put(c.id, c));
        return mine.stream()
            .filter(b -> byId.containsKey(b.circularId))
            .sorted(Comparator.comparing((HoCircularBranch b) -> b.deliveredAt).reversed())
            .map(b -> {
                HoCircular c = byId.get(b.circularId);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.id);
                m.put("title", c.title);
                m.put("body", c.body);
                m.put("titleHi", c.titleHi);
                m.put("bodyHi", c.bodyHi);
                m.put("category", c.category);
                m.put("audience", c.audience);
                m.put("needsAck", c.needsAck);
                m.put("sentAt", at(b.deliveredAt));
                m.put("sentByName", c.createdByName);
                m.put("recipients", b.recipients);
                m.put("acknowledgedAt", at(b.acknowledgedAt));
                m.put("acknowledgedByName", b.acknowledgedByName);
                return m;
            })
            .toList();
    }

    public Map<String, Object> acknowledge(UUID circularId) {
        AuthenticatedUser me = caller();
        if (!branchAdmin(me) || me.getSchoolId() == null) throw new AccessDeniedException("The branch admin or principal acknowledges circulars");
        UUID school = me.getSchoolId();
        AppUser actor = users.findById(me.getUserId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        HoCircularBranch b = tenants.inMaster(() -> copies.findByCircularId(circularId)).stream()
            .filter(x -> school.equals(x.schoolId) && x.deliveredAt != null)
            .findFirst().orElseThrow(() -> new ResourceNotFoundException("Circular not found"));
        if (b.acknowledgedAt == null) {
            b.acknowledgedAt = now();
            b.acknowledgedBy = actor.getId();
            b.acknowledgedByName = nameOf(actor);
            tenants.inMaster(() -> copies.save(b));
            activityLog.record(school, actor.getId(), actor.getEmail(), "HO_CIRCULAR_ACKNOWLEDGED", "HO_CIRCULAR", circularId, Map.of());
        }
        // Reading it to acknowledge it counts as opening the board copy.
        if (b.announcementId != null) {
            jdbc.update("UPDATE notifications SET is_read = TRUE WHERE recipient_user_id = ? AND announcement_id = ?", actor.getId(), b.announcementId);
        }
        return Map.of("acknowledgedAt", at(b.acknowledgedAt), "acknowledgedByName", b.acknowledgedByName);
    }
}

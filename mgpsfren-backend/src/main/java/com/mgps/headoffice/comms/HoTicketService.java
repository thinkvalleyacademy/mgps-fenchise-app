package com.mgps.headoffice.comms;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.headoffice.HeadOfficeAccess;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;

import static com.mgps.headoffice.comms.HoCircularService.*;

/**
 * Branch help requests to head office (#41). A branch admin or principal raises one; it stays OPEN until head office
 * answers (ANSWERED), goes back to OPEN when the branch writes again, and either side can close it. Each side is told
 * in its inbox when the other writes.
 */
@Service
public class HoTicketService {
    static final String HO_LINK = "/branch-communication/help/";
    static final String BRANCH_LINK = "/communication/head-office/help/";

    private final HoTicketRepository tickets;
    private final HoTicketMessageRepository messages;
    private final SchoolRepository schools;
    private final AppUserRepository users;
    private final TenantExecutionService tenants;
    private final HeadOfficeAccess access;
    private final ActivityLogService activityLog;
    private final JdbcTemplate jdbc;
    @Autowired(required = false) private NotificationService notifications;

    public HoTicketService(HoTicketRepository tickets, HoTicketMessageRepository messages, SchoolRepository schools,
                           AppUserRepository users, TenantExecutionService tenants, HeadOfficeAccess access,
                           ActivityLogService activityLog, JdbcTemplate jdbc) {
        this.tickets = tickets;
        this.messages = messages;
        this.schools = schools;
        this.users = users;
        this.tenants = tenants;
        this.access = access;
        this.activityLog = activityLog;
        this.jdbc = jdbc;
    }

    public record Raise(String subject, String category, String body) {}
    public record Reply(String body, Boolean close) {}

    // ------------------------------------------------------------------ branch side

    private AuthenticatedUser branchCaller() {
        AuthenticatedUser me = caller();
        if (!branchAdmin(me) || me.getSchoolId() == null) throw new AccessDeniedException("Help requests are raised by the branch admin or principal");
        return me;
    }

    public Map<String, Object> raise(Raise req) {
        AuthenticatedUser me = branchCaller();
        String subject = HoCommsRules.title(req.subject(), "request");
        String category = HoCommsRules.oneOf(req.category(), HoCommsRules.TICKET_CATEGORIES, "OTHER", "category");
        String body = HoCommsRules.body(req.body(), "message");
        AppUser actor = users.findById(me.getUserId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        School school = tenants.inMaster(() -> schools.findById(me.getSchoolId())).orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
        LocalDateTime now = now();

        HoTicket t = new HoTicket();
        t.id = UUID.randomUUID();
        t.schoolId = school.getId();
        t.schoolName = school.getName();
        t.subject = subject;
        t.category = category;
        t.status = HoCommsRules.OPEN;
        t.raisedBy = actor.getId();
        t.raisedByName = nameOf(actor);
        t.createdAt = now;
        t.updatedAt = now;
        HoTicketMessage m = message(t.id, false, actor.getId(), t.raisedByName, body, now);
        tenants.inMaster(() -> { tickets.save(t); messages.save(m); });
        activityLog.record(t.schoolId, actor.getId(), actor.getEmail(), "HO_HELP_RAISED", "HO_SUPPORT_TICKET", t.id, Map.of("subject", subject));
        tellHeadOffice(t, "New help request from " + t.schoolName, subject);
        return thread(t);
    }

    public List<Map<String, Object>> mine() {
        AuthenticatedUser me = branchCaller();
        UUID school = me.getSchoolId();
        return summaries(t -> school.equals(t.schoolId), null);
    }

    public Map<String, Object> myThread(UUID id) {
        return thread(ownTicket(id));
    }

    public Map<String, Object> branchReply(UUID id, Reply req) {
        AuthenticatedUser me = branchCaller();
        HoTicket t = ownTicket(id);
        AppUser actor = users.findById(me.getUserId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        boolean close = Boolean.TRUE.equals(req.close());
        String text = req.body() == null || req.body().isBlank() ? null : HoCommsRules.body(req.body(), "message");
        if (text == null && !close) throw new BusinessLogicException("Write a message.");
        LocalDateTime now = now();
        tenants.inMaster(() -> {
            if (text != null) messages.save(message(t.id, false, actor.getId(), nameOf(actor), text, now));
            t.status = close ? HoCommsRules.CLOSED : HoCommsRules.afterMessage(t.status, false);
            t.closedAt = close ? now : null;
            t.updatedAt = now;
            tickets.save(t);
        });
        activityLog.record(t.schoolId, actor.getId(), actor.getEmail(), close ? "HO_HELP_CLOSED" : "HO_HELP_REPLIED", "HO_SUPPORT_TICKET", t.id, Map.of());
        if (text != null) tellHeadOffice(t, (close ? "Closed by " : "Reply from ") + t.schoolName, t.subject);
        return thread(t);
    }

    private HoTicket ownTicket(UUID id) {
        AuthenticatedUser me = branchCaller();
        HoTicket t = tenants.inMaster(() -> tickets.findById(id)).orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        if (!me.getSchoolId().equals(t.schoolId)) throw new ResourceNotFoundException("Request not found");
        return t;
    }

    // ------------------------------------------------------------------ head office side

    public List<Map<String, Object>> all(String status) {
        String s = status == null || status.isBlank() || "ALL".equalsIgnoreCase(status) ? null : status.trim().toUpperCase(Locale.ROOT);
        return summaries(t -> access.canSee(t.schoolId), s);
    }

    public Map<String, Object> hoThread(UUID id) {
        return thread(visibleTicket(id));
    }

    public Map<String, Object> hoReply(UUID id, Reply req) {
        AuthenticatedUser me = caller();
        if (!me.hasRole(UserRole.SUPER_ADMIN)) throw new AccessDeniedException("Only the super admin answers help requests");
        HoTicket t = visibleTicket(id);
        boolean close = Boolean.TRUE.equals(req.close());
        String text = req.body() == null || req.body().isBlank() ? null : HoCommsRules.body(req.body(), "reply");
        if (text == null && !close) throw new BusinessLogicException("Write a reply.");
        if (text != null && !HoCommsRules.canReply(t.status, true)) throw new BusinessLogicException("The branch closed this request. They can reopen it by writing again.");
        AppUser actor = tenants.inMaster(() -> users.findById(me.getUserId())).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        String name = nameOf(actor);
        LocalDateTime now = now();
        tenants.inMaster(() -> {
            if (text != null) messages.save(message(t.id, true, actor.getId(), name, text, now));
            t.status = close ? HoCommsRules.CLOSED : HoCommsRules.afterMessage(t.status, true);
            t.closedAt = close ? now : null;
            t.updatedAt = now;
            tickets.save(t);
            activityLog.record(t.schoolId, actor.getId(), actor.getEmail(), close ? "HO_HELP_CLOSED" : "HO_HELP_ANSWERED", "HO_SUPPORT_TICKET", t.id, Map.of());
        });
        School school = tenants.inMaster(() -> schools.findById(t.schoolId)).orElse(null);
        if (school != null && notifications != null) {
            String title = close ? "Head office closed: " + t.subject : "Head office replied: " + t.subject;
            String body = text != null ? snippet(text) : "Your help request is closed. Write again to reopen it.";
            try {
                tenants.inTenant(school, () -> notifications.notify(new NotificationMessage(t.schoolId, t.raisedBy, title, body, "HEAD_OFFICE", BRANCH_LINK + t.id)));
            } catch (RuntimeException ignored) { }
        }
        return thread(t);
    }

    private HoTicket visibleTicket(UUID id) {
        HoTicket t = tenants.inMaster(() -> tickets.findById(id)).orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        if (!access.canSee(t.schoolId)) throw new ResourceNotFoundException("Request not found");
        return t;
    }

    // ------------------------------------------------------------------ shared

    private void tellHeadOffice(HoTicket t, String title, String body) {
        if (notifications == null) return;
        try {
            tenants.inMaster(() -> {
                List<UUID> admins = jdbc.queryForList("SELECT id FROM app_users WHERE role = 'SUPER_ADMIN' AND status = 'ACTIVE'", UUID.class);
                for (UUID a : admins) notifications.notify(new NotificationMessage(t.schoolId, a, title, body, "HEAD_OFFICE", HO_LINK + t.id));
            });
        } catch (RuntimeException ignored) { }
    }

    private static String snippet(String s) { return s.length() > 180 ? s.substring(0, 177) + "…" : s; }

    private static HoTicketMessage message(UUID ticket, boolean fromHo, UUID author, String name, String body, LocalDateTime at) {
        HoTicketMessage m = new HoTicketMessage();
        m.id = UUID.randomUUID();
        m.ticketId = ticket;
        m.fromHeadOffice = fromHo;
        m.authorId = author;
        m.authorName = name;
        m.body = body;
        m.createdAt = at;
        return m;
    }

    private List<Map<String, Object>> summaries(java.util.function.Predicate<HoTicket> which, String status) {
        List<HoTicket> list = tenants.inMaster(() -> tickets.findAll()).stream()
            .filter(which)
            .filter(t -> status == null || status.equals(t.status))
            .sorted(Comparator.comparing((HoTicket t) -> HoCommsRules.CLOSED.equals(t.status))
                .thenComparing(t -> t.updatedAt, Comparator.reverseOrder()))
            .limit(300)
            .toList();
        Map<UUID, Integer> counts = new HashMap<>();
        Map<UUID, Boolean> lastFromHo = new HashMap<>();
        if (!list.isEmpty()) {
            Set<UUID> ids = new HashSet<>(list.stream().map(t -> t.id).toList());
            tenants.inMaster(() -> messages.findByTicketIdIn(ids)).stream()
                .sorted(Comparator.comparing(m -> m.createdAt))
                .forEach(m -> { counts.merge(m.ticketId, 1, Integer::sum); lastFromHo.put(m.ticketId, m.fromHeadOffice); });
        }
        return list.stream().map(t -> {
            Map<String, Object> m = head(t);
            m.put("messages", counts.getOrDefault(t.id, 0));
            m.put("lastFromHeadOffice", lastFromHo.getOrDefault(t.id, false));
            return m;
        }).toList();
    }

    private static Map<String, Object> head(HoTicket t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.id);
        m.put("schoolId", t.schoolId);
        m.put("schoolName", t.schoolName);
        m.put("subject", t.subject);
        m.put("category", t.category);
        m.put("status", t.status);
        m.put("raisedByName", t.raisedByName);
        m.put("createdAt", at(t.createdAt));
        m.put("updatedAt", at(t.updatedAt));
        m.put("closedAt", at(t.closedAt));
        return m;
    }

    private Map<String, Object> thread(HoTicket t) {
        Map<String, Object> m = head(t);
        List<Map<String, Object>> list = tenants.inMaster(() -> messages.findByTicketIdOrderByCreatedAtAsc(t.id)).stream()
            .map(x -> {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("id", x.id);
                r.put("fromHeadOffice", x.fromHeadOffice);
                r.put("authorName", x.authorName);
                r.put("body", x.body);
                r.put("createdAt", at(x.createdAt));
                return r;
            })
            .toList();
        m.put("thread", list);
        return m;
    }
}

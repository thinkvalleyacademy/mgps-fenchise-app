package com.mgps.communication.query;

import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.access.AccessScopeService;
import com.mgps.access.TeacherClassAssignment;
import com.mgps.access.TeacherClassAssignmentRepository;
import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.dto.CommunicationDtos.Attachment;
import com.mgps.communication.query.ParentQuery.Status;
import com.mgps.communication.query.QueryDtos.*;
import com.mgps.communication.service.AnnouncementService;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.storage.FileStorageService;
import com.mgps.student.entity.Student;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Parents ask the school a question about their child; the school (admin, principal, the
 * class's teachers, or whoever it is assigned to) answers in the same thread and marks it
 * resolved. Each side is told in the app when the other writes.
 */
@Service
@Transactional
public class QueryService {

    static final Set<String> CATEGORIES = Set.of("FEES", "ATTENDANCE", "ACADEMIC", "TRANSPORT", "HEALTH", "OTHER");
    static final Set<UserRole> STAFF = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL, UserRole.TEACHER,
        UserRole.ACCOUNTANT, UserRole.STAFF);
    static final Set<UserRole> LEADS = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL);
    static final int MAX_OPEN_PER_PARENT = 20;
    static final int MAX_BODY = 4000;
    static final String LINK = "/communication/queries/";

    private final ParentQueryRepository queries;
    private final QueryMessageRepository messages;
    private final StudentRepository students;
    private final AcademicClassRepository classes;
    private final AppUserRepository users;
    private final TeacherClassAssignmentRepository teacherClasses;
    private final AccessScopeService accessScope;
    private final TenantGuard tenantGuard;
    private final NotificationService notifications;
    private final ActivityLogService activityLog;

    @Autowired(required = false)
    private FileStorageService files;
    @Autowired(required = false)
    private ObjectProvider<com.mgps.account.AccountService> accounts;

    public QueryService(ParentQueryRepository queries, QueryMessageRepository messages, StudentRepository students,
                        AcademicClassRepository classes, AppUserRepository users, TeacherClassAssignmentRepository teacherClasses,
                        AccessScopeService accessScope, TenantGuard tenantGuard, NotificationService notifications,
                        ActivityLogService activityLog) {
        this.queries = queries;
        this.messages = messages;
        this.students = students;
        this.classes = classes;
        this.users = users;
        this.teacherClasses = teacherClasses;
        this.accessScope = accessScope;
        this.tenantGuard = tenantGuard;
        this.notifications = notifications;
        this.activityLog = activityLog;
    }

    // ---------------------------------------------------------------- parents

    public QueryThread ask(NewQuery req) {
        AccessScopeService.Scope scope = accessScope.currentScope();
        if (!scope.isChildScoped()) throw new AccessDeniedException("Only parents ask questions here");
        if (req.studentId() == null || !scope.studentIds().contains(req.studentId())) {
            throw new AccessDeniedException("You can ask only about your own child");
        }
        Student child = students.findById(req.studentId()).orElseThrow(() -> new ResourceNotFoundException("Child not found"));
        tenantGuard.assertSchoolAccessible(child.getSchoolId());
        String category = req.category() == null ? "OTHER" : req.category().trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(category)) throw new BusinessLogicException("Choose what the question is about");
        String subject = required(req.subject(), "Subject", 200);
        String body = required(req.body(), "Message", MAX_BODY);
        UUID me = accessScope.currentUserId();
        if (queries.countByParentUserIdAndStatusNot(me, Status.RESOLVED) >= MAX_OPEN_PER_PARENT) {
            throw new BusinessLogicException("You have " + MAX_OPEN_PER_PARENT + " open questions. Add to one of them, or wait for the school to answer.");
        }
        ParentQuery q = queries.save(new ParentQuery(child.getSchoolId(), child.getId(), child.getClassId(), me, category, subject));
        addMessage(q, me, false, body, req.attachment());
        String who = nameOf(me);
        for (UUID staff : schoolSideRecipients(q)) {
            notifications.notify(new NotificationMessage(q.getSchoolId(), staff, "New question from " + who + ": " + subject,
                childName(child) + " · " + label(category) + "\n" + preview(body), "MESSAGE", LINK + q.getId()));
        }
        activityLog.recordByCurrentUser(q.getSchoolId(), "QUERY_ASKED", "PARENT_QUERY", q.getId(), Map.of("category", category));
        return thread(q);
    }

    // ---------------------------------------------------------------- both sides

    @Transactional(readOnly = true)
    public List<QueryView> list(UUID schoolId, String filter) {
        AccessScopeService.Scope scope = accessScope.currentScope();
        UUID me = accessScope.currentUserId();
        List<ParentQuery> list;
        boolean school;
        if (scope.isChildScoped() && !isStaff(scope)) {
            school = false;
            list = queries.findByParentUserIdOrderByLastMessageAtDesc(me);
        } else {
            requireStaff(scope);
            tenantGuard.assertSchoolAccessible(schoolId);
            school = true;
            list = queries.findBySchoolIdOrderByLastMessageAtDesc(schoolId).stream().filter(q -> canSee(q, scope, me)).toList();
        }
        String f = filter == null ? "open" : filter;
        list = list.stream().filter(q -> switch (f) {
            case "mine" -> me.equals(q.getAssignedTo()) && q.getStatus() != Status.RESOLVED;
            case "unassigned" -> q.getAssignedTo() == null && q.getStatus() != Status.RESOLVED;
            case "resolved" -> q.getStatus() == Status.RESOLVED;
            case "all" -> true;
            default -> q.getStatus() != Status.RESOLVED;
        }).toList();
        return views(list, school);
    }

    public QueryThread open(UUID queryId) {
        ParentQuery q = visible(queryId);
        q.seenBy(isSchoolSide(q));
        return thread(queries.save(q));
    }

    public QueryThread reply(UUID queryId, Reply reply) {
        ParentQuery q = visible(queryId);
        boolean fromSchool = isSchoolSide(q);
        String body = required(reply.body(), "Message", MAX_BODY);
        UUID me = accessScope.currentUserId();
        Status before = q.getStatus();
        addMessage(q, me, fromSchool, body, reply.attachment());
        if (fromSchool) {
            String lang = languageOf(q.getParentUserId());
            notifications.notify(new NotificationMessage(q.getSchoolId(), q.getParentUserId(),
                "hi".equals(lang) ? "स्कूल ने आपके प्रश्न का उत्तर दिया: " + q.getSubject() : "The school replied: " + q.getSubject(),
                nameOf(me) + ": " + preview(body), "MESSAGE", LINK + q.getId()));
        } else {
            Collection<UUID> to = q.getAssignedTo() != null ? List.of(q.getAssignedTo()) : schoolSideRecipients(q);
            for (UUID staff : to) {
                notifications.notify(new NotificationMessage(q.getSchoolId(), staff,
                    (before == Status.RESOLVED ? "Question reopened: " : "Parent replied: ") + q.getSubject(),
                    nameOf(me) + ": " + preview(body), "MESSAGE", LINK + q.getId()));
            }
            if (before == Status.RESOLVED) {
                activityLog.recordByCurrentUser(q.getSchoolId(), "QUERY_REOPENED", "PARENT_QUERY", q.getId(), Map.of());
            }
        }
        return thread(q);
    }

    /** The school closes it once answered; the parent can also close their own. */
    public QueryThread resolve(UUID queryId, Resolve resolve) {
        ParentQuery q = visible(queryId);
        if (q.getStatus() == Status.RESOLVED) return thread(q);
        boolean school = isSchoolSide(q);
        UUID me = accessScope.currentUserId();
        String note = resolve == null ? null : trim(resolve.note());
        if (note != null) addMessage(q, me, school, note, null);
        q.resolve(me);
        queries.save(q);
        if (school) {
            String lang = languageOf(q.getParentUserId());
            notifications.notify(new NotificationMessage(q.getSchoolId(), q.getParentUserId(),
                "hi".equals(lang) ? "आपका प्रश्न हल हो गया: " + q.getSubject() : "Your question was resolved: " + q.getSubject(),
                note != null ? preview(note) : "If anything is still unclear, reply in the same thread to reopen it.",
                "MESSAGE", LINK + q.getId()));
        }
        activityLog.recordByCurrentUser(q.getSchoolId(), "QUERY_RESOLVED", "PARENT_QUERY", q.getId(), Map.of("by", school ? "SCHOOL" : "PARENT"));
        return thread(q);
    }

    /** Admin and principal hand a question to a member of staff. */
    public QueryThread assign(UUID queryId, Assign assign) {
        ParentQuery q = visible(queryId);
        AccessScopeService.Scope scope = accessScope.currentScope();
        if (!canAssign(scope)) throw new AccessDeniedException("Only the school admin or principal assigns questions");
        if (assign == null || assign.userId() == null) throw new BusinessLogicException("Choose who should answer");
        AppUser to = users.findById(assign.userId()).filter(u -> q.getSchoolId().equals(u.getSchoolId()))
            .filter(u -> u.getRoles().stream().anyMatch(STAFF::contains))
            .orElseThrow(() -> new BusinessLogicException("Choose a member of staff of this school"));
        q.assign(to.getId());
        queries.save(q);
        UUID me = accessScope.currentUserId();
        if (!to.getId().equals(me)) {
            notifications.notify(new NotificationMessage(q.getSchoolId(), to.getId(), "Question assigned to you: " + q.getSubject(),
                nameOf(me) + " asked you to answer " + nameOf(q.getParentUserId()) + ".", "MESSAGE", LINK + q.getId()));
        }
        activityLog.recordByCurrentUser(q.getSchoolId(), "QUERY_ASSIGNED", "PARENT_QUERY", q.getId(), Map.of("assignedTo", to.getId().toString()));
        return thread(q);
    }

    @Transactional(readOnly = true)
    public List<Assignee> assignees(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        requireStaff(accessScope.currentScope());
        return users.findBySchoolId(schoolId).stream()
            .filter(u -> u.getRoles().stream().anyMatch(STAFF::contains))
            .filter(u -> u.getStatus() == null || "ACTIVE".equals(u.getStatus().name()))
            .map(u -> new Assignee(u.getId(), u.getDisplayName(), u.getRole() == null ? null : u.getRole().name()))
            .sorted(Comparator.comparing(Assignee::name, String.CASE_INSENSITIVE_ORDER))
            .toList();
    }

    /** Open questions and those with something unread, for badges. */
    @Transactional(readOnly = true)
    public Counts counts(UUID schoolId) {
        AccessScopeService.Scope scope = accessScope.currentScope();
        UUID me = accessScope.currentUserId();
        if (scope.isChildScoped() && !isStaff(scope)) {
            List<ParentQuery> mine = queries.findByParentUserIdOrderByLastMessageAtDesc(me);
            return new Counts((int) mine.stream().filter(q -> q.getStatus() != Status.RESOLVED).count(),
                (int) mine.stream().filter(ParentQuery::isParentUnread).count());
        }
        if (!isStaff(scope)) return new Counts(0, 0);
        tenantGuard.assertSchoolAccessible(schoolId);
        List<ParentQuery> list = queries.findBySchoolIdOrderByLastMessageAtDesc(schoolId).stream().filter(q -> canSee(q, scope, me)).toList();
        return new Counts((int) list.stream().filter(q -> q.getStatus() != Status.RESOLVED).count(),
            (int) list.stream().filter(q -> q.isSchoolUnread() && q.getStatus() != Status.RESOLVED).count());
    }

    @Transactional(readOnly = true)
    public QueryMessage attachment(UUID queryId, UUID messageId) {
        ParentQuery q = visible(queryId);
        QueryMessage m = messages.findById(messageId).filter(x -> x.getQueryId().equals(q.getId()) && x.getAttachmentRef() != null)
            .orElseThrow(() -> new ResourceNotFoundException("File not found"));
        return m;
    }

    // ---------------------------------------------------------------- rules

    /** Parents see their own; admin, principal and other school-wide staff see all; teachers see their classes' and their own. */
    static boolean canSee(ParentQuery q, AccessScopeService.Scope scope, UUID me) {
        if (me != null && me.equals(q.getParentUserId())) return true;
        if (!isStaff(scope)) return false;
        if (scope.unrestricted()) return true;
        return (me != null && me.equals(q.getAssignedTo())) || (q.getClassId() != null && scope.canSeeClass(q.getClassId()));
    }

    static boolean isStaff(AccessScopeService.Scope scope) {
        return scope.roles() != null && scope.roles().stream().anyMatch(STAFF::contains);
    }

    static boolean canAssign(AccessScopeService.Scope scope) {
        return scope.roles() != null && scope.roles().stream().anyMatch(LEADS::contains);
    }

    private ParentQuery visible(UUID queryId) {
        ParentQuery q = queries.findById(queryId).orElseThrow(() -> new ResourceNotFoundException("Question not found"));
        tenantGuard.assertSchoolAccessible(q.getSchoolId());
        if (!canSee(q, accessScope.currentScope(), accessScope.currentUserId())) {
            throw new AccessDeniedException("This question is not yours to see");
        }
        return q;
    }

    private boolean isSchoolSide(ParentQuery q) {
        return !Objects.equals(accessScope.currentUserId(), q.getParentUserId());
    }

    private void requireStaff(AccessScopeService.Scope scope) {
        if (!isStaff(scope)) throw new AccessDeniedException("For school staff");
    }

    /** Admin and principal, plus the class's teachers. */
    private Set<UUID> schoolSideRecipients(ParentQuery q) {
        Set<UUID> to = new LinkedHashSet<>();
        users.findBySchoolId(q.getSchoolId()).stream()
            .filter(u -> u.getRoles().stream().anyMatch(LEADS::contains))
            .forEach(u -> to.add(u.getId()));
        if (q.getClassId() != null) {
            teacherClasses.findByClassId(q.getClassId()).stream().map(TeacherClassAssignment::getTeacherUserId).forEach(to::add);
        }
        to.remove(q.getParentUserId());
        return to;
    }

    private void addMessage(ParentQuery q, UUID author, boolean fromSchool, String body, Attachment attachment) {
        QueryMessage m = new QueryMessage(q.getId(), author, nameOf(author), fromSchool, body);
        if (attachment != null && attachment.dataUrl() != null && !attachment.dataUrl().isBlank()) {
            m.attach(AnnouncementService.storeFile(files, q.getSchoolId(), attachment), AnnouncementService.cleanName(attachment.name()));
        }
        messages.save(m);
        q.messageFrom(fromSchool);
        q.seenBy(fromSchool);
        queries.save(q);
    }

    private QueryThread thread(ParentQuery q) {
        AccessScopeService.Scope scope = accessScope.currentScope();
        UUID me = accessScope.currentUserId();
        boolean school = isSchoolSide(q);
        List<MessageView> list = messages.findByQueryIdOrderByCreatedAtAsc(q.getId()).stream()
            .map(m -> new MessageView(m.getId(), m.getAuthorName(), m.isFromSchool(), Objects.equals(me, m.getAuthorUserId()),
                m.getBody(), m.getAttachmentName(), m.getCreatedAt()))
            .toList();
        return new QueryThread(views(List.of(q), school).get(0), list, school && canAssign(scope), true);
    }

    private List<QueryView> views(List<ParentQuery> list, boolean school) {
        if (list.isEmpty()) return List.of();
        Map<UUID, Student> kids = students.findAllById(list.stream().map(ParentQuery::getStudentId).collect(Collectors.toSet()))
            .stream().collect(Collectors.toMap(Student::getId, Function.identity()));
        Set<UUID> userIds = new HashSet<>();
        list.forEach(q -> { userIds.add(q.getParentUserId()); if (q.getAssignedTo() != null) userIds.add(q.getAssignedTo()); });
        Map<UUID, String> names = users.findAllById(userIds).stream().collect(Collectors.toMap(AppUser::getId, AppUser::getDisplayName, (a, b) -> a));
        Map<UUID, String> classNames = new HashMap<>();
        list.stream().map(ParentQuery::getClassId).filter(Objects::nonNull).distinct()
            .forEach(id -> classes.findById(id).ifPresent(c -> classNames.put(id, c.getName())));
        Map<UUID, List<QueryMessage>> byQuery = messages.findByQueryIdInOrderByCreatedAtAsc(list.stream().map(ParentQuery::getId).toList())
            .stream().collect(Collectors.groupingBy(QueryMessage::getQueryId));
        return list.stream().map(q -> {
            List<QueryMessage> ms = byQuery.getOrDefault(q.getId(), List.of());
            QueryMessage last = ms.isEmpty() ? null : ms.get(ms.size() - 1);
            Student s = kids.get(q.getStudentId());
            return new QueryView(q.getId(), q.getStudentId(), s == null ? "Child" : childName(s), classNames.get(q.getClassId()),
                names.getOrDefault(q.getParentUserId(), "Parent"), q.getCategory(), q.getSubject(), q.getStatus().name(),
                q.getAssignedTo(), q.getAssignedTo() == null ? null : names.get(q.getAssignedTo()),
                school ? q.isSchoolUnread() : q.isParentUnread(), ms.size(),
                last == null ? null : preview(last.getBody()), last != null && last.isFromSchool(),
                q.getLastMessageAt(), q.getCreatedAt(), q.getResolvedAt());
        }).toList();
    }

    private String nameOf(UUID userId) {
        if (userId == null) return "School";
        return users.findById(userId).map(AppUser::getDisplayName).orElse("Someone");
    }

    private String languageOf(UUID userId) {
        com.mgps.account.AccountService a = accounts == null ? null : accounts.getIfAvailable();
        if (a == null) return "en";
        try {
            return a.preferencesOf(userId).language();
        } catch (RuntimeException e) {
            return "en";
        }
    }

    private static String childName(Student s) {
        return (Objects.toString(s.getFirstName(), "") + " " + Objects.toString(s.getLastName(), "")).trim();
    }

    static String label(String category) {
        return switch (category) {
            case "FEES" -> "Fees";
            case "ATTENDANCE" -> "Attendance or leave";
            case "ACADEMIC" -> "Studies";
            case "TRANSPORT" -> "Transport";
            case "HEALTH" -> "Health";
            default -> "Other";
        };
    }

    static String preview(String body) {
        String one = body.replaceAll("\\s+", " ").trim();
        return one.length() > 160 ? one.substring(0, 157) + "…" : one;
    }

    private static String required(String value, String what, int max) {
        String v = trim(value);
        if (v == null) throw new BusinessLogicException(what + " is required");
        if (v.length() > max) throw new BusinessLogicException(what + " is too long (at most " + max + " characters)");
        return v;
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}

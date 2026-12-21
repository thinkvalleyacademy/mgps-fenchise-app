package com.mgps.student.contacts;

import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.access.AccessScopeService;
import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.privacy.PersonalData;
import com.mgps.student.contacts.ContactChangeRequest.Status;
import com.mgps.student.contacts.ContactDtos.*;
import com.mgps.student.dto.StudentDetailsDto;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentDetails;
import com.mgps.student.repository.StudentDetailsRepository;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Parents keep their child's emergency contacts and pickup list up to date by proposing a
 * change; the school checks it and approves (applied to the child's record) or rejects it.
 * Nothing a parent sends changes the record until the school approves.
 */
@Service
@Transactional
public class ContactChangeService {

    static final Set<String> RELATIONS = Set.of("Mother", "Father", "Grandparent", "Uncle", "Aunt", "Sibling", "Guardian",
        "Neighbour", "Driver", "Other");
    static final int MAX_PICKUP_PEOPLE = 6;

    private final ContactChangeRepository requests;
    private final StudentRepository students;
    private final StudentDetailsRepository details;
    private final AcademicClassRepository classes;
    private final AccessScopeService accessScope;
    private final TenantGuard tenantGuard;
    private final ActivityLogService activityLog;
    private final NotificationService notifications;

    /** The school's copy of user accounts, for showing who acted by name. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.user.repository.AppUserRepository users;

    public ContactChangeService(ContactChangeRepository requests, StudentRepository students, StudentDetailsRepository details,
                                AcademicClassRepository classes, AccessScopeService accessScope, TenantGuard tenantGuard,
                                ActivityLogService activityLog, NotificationService notifications) {
        this.requests = requests;
        this.students = students;
        this.details = details;
        this.classes = classes;
        this.accessScope = accessScope;
        this.tenantGuard = tenantGuard;
        this.activityLog = activityLog;
        this.notifications = notifications;
    }

    // ---------------------------------------------------------------- parents

    @Transactional(readOnly = true)
    public List<ParentView> myChildren() {
        AccessScopeService.Scope scope = accessScope.currentScope();
        if (!scope.isChildScoped()) return List.of();
        return students.findAllById(scope.studentIds()).stream()
            .sorted(java.util.Comparator.comparing(Student::getFirstName, java.util.Comparator.nullsLast(String::compareToIgnoreCase)))
            .map(s -> new ParentView(s.getId(), nameOf(s), onFile(s.getId()),
                requests.findFirstByStudentIdOrderByCreatedAtDesc(s.getId()).map(r -> view(r, s, false)).orElse(null)))
            .toList();
    }

    public RequestView request(UUID studentId, ChangeRequestBody body) {
        Student child = requireMyChild(studentId);
        if (body == null || body.contacts() == null) throw new BusinessLogicException("Nothing to change");
        Contacts proposed = clean(body.contacts());
        if (proposed.equals(onFile(studentId))) {
            throw new BusinessLogicException("These are the same as the details the school already has");
        }
        AuthenticatedUser me = me();
        // A newer request replaces one still waiting, so the school only sees the latest.
        for (ContactChangeRequest old : requests.findByStudentIdAndStatus(studentId, Status.PENDING)) {
            old.decide(Status.WITHDRAWN, nameOf(me), "Replaced by a newer request");
        }
        ContactChangeRequest saved = requests.save(new ContactChangeRequest(studentId, me.getUserId(), nameOf(me), proposed,
            trimTo(body.note(), 500)));
        activityLog.recordByCurrentUser(child.getSchoolId(), "CONTACT_CHANGE_REQUESTED", "STUDENT", studentId,
            Map.of("requestId", saved.getId().toString()));
        return view(saved, child, false);
    }

    // ---------------------------------------------------------------- school

    @Transactional(readOnly = true)
    public List<RequestView> list(UUID schoolId, boolean pendingOnly) {
        tenantGuard.assertSchoolAccessible(schoolId);
        List<ContactChangeRequest> rows = pendingOnly ? requests.findByStatusOrderByCreatedAtAsc(Status.PENDING)
            : requests.findTop20ByOrderByCreatedAtDesc();
        return rows.stream().map(r -> view(r, students.findById(r.getStudentId()).orElse(null), true)).toList();
    }

    @Transactional(readOnly = true)
    public long pendingCount(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        return requests.countByStatus(Status.PENDING);
    }

    public RequestView approve(UUID requestId, String note) {
        ContactChangeRequest r = pending(requestId);
        Student child = students.findById(r.getStudentId()).orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        tenantGuard.assertSchoolAccessible(child.getSchoolId());
        Contacts c = r.contacts();
        StudentDetails d = details.findById(child.getId()).orElseGet(() -> new StudentDetails(child.getId()));
        // Empty strings clear a field; every contact field is sent, so the record ends up exactly as proposed.
        d.apply(new StudentDetailsDto(null, nz(c.guardian2Name()), nz(c.guardian2Phone()), nz(c.guardian2Relation()),
            nz(c.emergencyName()), nz(c.emergencyPhone()), nz(c.emergencyRelation()), nz(c.pickupPeople()),
            null, null, null, null, null, null, null));
        details.save(d);
        r.decide(Status.APPROVED, nameOf(me()), trimTo(note, 500));
        activityLog.recordByCurrentUser(child.getSchoolId(), "CONTACT_CHANGE_APPROVED", "STUDENT", child.getId(),
            Map.of("requestId", r.getId().toString()));
        tell(child, r, "Contact details updated",
            "The school has updated " + child.getFirstName() + "'s emergency contacts and pickup list as you asked.");
        return view(r, child, true);
    }

    public RequestView reject(UUID requestId, String note) {
        ContactChangeRequest r = pending(requestId);
        if (note == null || note.isBlank()) {
            throw new BusinessLogicException("Add a short reason so the parent knows what to do next");
        }
        Student child = students.findById(r.getStudentId()).orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        tenantGuard.assertSchoolAccessible(child.getSchoolId());
        r.decide(Status.REJECTED, nameOf(me()), trimTo(note, 500));
        activityLog.recordByCurrentUser(child.getSchoolId(), "CONTACT_CHANGE_REJECTED", "STUDENT", child.getId(),
            Map.of("requestId", r.getId().toString()));
        tell(child, r, "Contact change not made",
            "The school did not make the change to " + child.getFirstName() + "'s contacts: " + note.trim());
        return view(r, child, true);
    }

    // ---------------------------------------------------------------- helpers

    private void tell(Student child, ContactChangeRequest r, String title, String body) {
        notifications.notify(new NotificationMessage(child.getSchoolId(), r.getRequestedBy(), title, body, "ACCOUNT"));
    }

    private ContactChangeRequest pending(UUID id) {
        ContactChangeRequest r = requests.findById(id).orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        if (r.getStatus() != Status.PENDING) {
            throw new BusinessLogicException("This request was already " + r.getStatus().name().toLowerCase());
        }
        return r;
    }

    private Contacts onFile(UUID studentId) {
        return details.findById(studentId)
            .map(d -> new Contacts(d.getEmergencyName(), d.getEmergencyPhone(), d.getEmergencyRelation(),
                d.getGuardian2Name(), d.getGuardian2Phone(), d.getGuardian2Relation(), d.getPickupPeople()))
            .map(ContactChangeService::nullBlanks)
            .orElse(new Contacts(null, null, null, null, null, null, null));
    }

    private RequestView view(ContactChangeRequest r, Student s, boolean forSchool) {
        Contacts current = s == null ? null : onFile(s.getId());
        // The school sees the numbers on file masked (they are already in the child record);
        // the proposed numbers in full, since they need checking.
        if (forSchool && current != null) {
            current = new Contacts(current.emergencyName(), PersonalData.maskPhone(current.emergencyPhone()), current.emergencyRelation(),
                current.guardian2Name(), PersonalData.maskPhone(current.guardian2Phone()), current.guardian2Relation(), current.pickupPeople());
        }
        String className = s == null || s.getClassId() == null ? null
            : classes.findById(s.getClassId()).map(c -> c.getName()).orElse(null);
        return new RequestView(r.getId(), r.getStudentId(), s == null ? "Removed child" : nameOf(s),
            s == null ? null : s.getAdmissionNumber(), className, r.getRequestedByName(), r.getParentNote(),
            r.getStatus().name(), current, r.contacts(), r.getDecidedByName(), r.getDecidedAt(), r.getDecisionNote(),
            r.getCreatedAt());
    }

    static Contacts clean(Contacts c) {
        String ePhone = phone(c.emergencyPhone(), "Emergency contact phone");
        String gPhone = phone(c.guardian2Phone(), "Second guardian phone");
        String eName = trimTo(c.emergencyName(), 100);
        String gName = trimTo(c.guardian2Name(), 100);
        if (eName == null || ePhone == null) {
            throw new BusinessLogicException("Give an emergency contact's name and phone: the school calls them if they can't reach you");
        }
        if ((gName == null) != (gPhone == null)) {
            throw new BusinessLogicException("Give both the second guardian's name and phone, or leave both empty");
        }
        List<String> pickup = c.pickupPeople() == null ? List.of()
            : c.pickupPeople().lines().map(String::trim).filter(x -> !x.isEmpty()).toList();
        if (pickup.size() > MAX_PICKUP_PEOPLE) {
            throw new BusinessLogicException("List at most " + MAX_PICKUP_PEOPLE + " people who may collect your child");
        }
        if (pickup.stream().anyMatch(x -> x.length() > 120)) {
            throw new BusinessLogicException("Keep each pickup person to one short line: name, relation and phone");
        }
        return nullBlanks(new Contacts(eName, ePhone, relation(c.emergencyRelation()), gName, gPhone,
            gName == null ? null : relation(c.guardian2Relation()), pickup.isEmpty() ? null : String.join("\n", pickup)));
    }

    private static String relation(String r) {
        if (r == null || r.isBlank()) return null;
        String v = r.trim();
        return RELATIONS.stream().filter(x -> x.equalsIgnoreCase(v)).findFirst()
            .orElseThrow(() -> new BusinessLogicException("Relation should be one of " + String.join(", ", RELATIONS.stream().sorted().toList())));
    }

    private static String phone(String p, String label) {
        if (p == null || p.isBlank()) return null;
        String digits = p.replaceAll("[^0-9]", "");
        if (digits.length() == 12 && digits.startsWith("91")) digits = digits.substring(2);
        if (digits.length() == 11 && digits.startsWith("0")) digits = digits.substring(1);
        if (digits.length() != 10) throw new BusinessLogicException(label + " should have 10 digits");
        return digits;
    }

    private static Contacts nullBlanks(Contacts c) {
        return new Contacts(blank(c.emergencyName()), blank(c.emergencyPhone()), blank(c.emergencyRelation()),
            blank(c.guardian2Name()), blank(c.guardian2Phone()), blank(c.guardian2Relation()), blank(c.pickupPeople()));
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String trimTo(String s, int max) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private Student requireMyChild(UUID studentId) {
        Student student = students.findById(studentId).orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        AccessScopeService.Scope scope = accessScope.currentScope();
        if (!scope.isChildScoped() || !scope.studentIds().contains(studentId)) {
            throw new AccessDeniedException("This child is not linked to your account");
        }
        return student;
    }

    private static String nameOf(Student s) {
        return ((s.getFirstName() == null ? "" : s.getFirstName()) + " " + (s.getLastName() == null ? "" : s.getLastName())).trim();
    }

    /** "Rajesh Sharma" for the parent or staff member acting; their email if the name isn't on file. */
    private String nameOf(AuthenticatedUser u) {
        if (users == null) return u.getUsername();
        return users.findById(u.getUserId())
            .map(x -> ((x.getFirstName() == null ? "" : x.getFirstName()) + " " + (x.getLastName() == null ? "" : x.getLastName())).trim())
            .filter(n -> !n.isEmpty())
            .orElse(u.getUsername());
    }

    private static AuthenticatedUser me() {
        Object principal = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (principal instanceof AuthenticatedUser user) return user;
        throw new AccessDeniedException("Sign in first");
    }
}

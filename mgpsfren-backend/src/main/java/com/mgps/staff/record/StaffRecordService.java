package com.mgps.staff.record;

import com.mgps.access.AccessAdminService;
import com.mgps.access.AccessDtos.ClassRef;
import com.mgps.access.AccessDtos.TeacherClassesRequest;
import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicSubject;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicSubjectRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.privacy.PersonalData;
import com.mgps.staff.entity.StaffMember;
import com.mgps.staff.service.StaffService;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * A staff member's full record: details, the portal login that belongs to them (matched by
 * email), the classes they teach (through that login) and the subjects they teach, and
 * their documents.
 */
@Service
@Transactional
public class StaffRecordService {

    public record Details(String gender, String bloodGroup, String emergencyName, String emergencyPhone,
                          String emergencyRelation, String idType, String idNumber) {}

    public record SubjectRef(UUID subjectId, String name, String className) {}

    public record Login(UUID userId, String email, String name, List<String> roles, boolean linked) {}

    public record StaffRecord(UUID staffId, Details details, Login login, List<ClassRef> classes,
                              List<SubjectRef> subjects, boolean canAssignClasses) {}

    /** userId links a login to this person; unlinkLogin removes the link (email matching applies again). */
    public record UpdateRequest(Details details, List<UUID> subjectIds, List<UUID> classIds, UUID userId, Boolean unlinkLogin) {}

    public record DocumentView(UUID documentId, String documentType, String fileName, String remarks, java.time.LocalDateTime uploadedAt) {}

    static final Set<String> ID_TYPES = Set.of("AADHAAR", "PAN", "VOTER_ID", "PASSPORT", "DRIVING_LICENCE");
    static final Set<String> BLOOD = Set.of("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-");

    private final StaffService staffService;
    private final StaffDetailsRepository detailsRepository;
    private final StaffDocumentRepository documentRepository;
    private final AppUserRepository users;
    private final AccessAdminService accessAdmin;
    private final AcademicSubjectRepository subjects;
    private final AcademicClassRepository classes;

    @Autowired(required = false)
    private com.mgps.audit.ActivityLogService activityLog;

    public StaffRecordService(StaffService staffService, StaffDetailsRepository detailsRepository,
                              StaffDocumentRepository documentRepository, AppUserRepository users,
                              AccessAdminService accessAdmin, AcademicSubjectRepository subjects, AcademicClassRepository classes) {
        this.staffService = staffService;
        this.detailsRepository = detailsRepository;
        this.documentRepository = documentRepository;
        this.users = users;
        this.accessAdmin = accessAdmin;
        this.subjects = subjects;
        this.classes = classes;
    }

    /** "XXXX XXXX 1234": enough to recognise the document, not to copy it. */
    static String maskId(String v) {
        if (v == null || v.isBlank()) return null;
        String t = v.replaceAll("\\s", "");
        return t.length() <= 4 ? "••••" : "•".repeat(Math.min(8, t.length() - 4)) + t.substring(t.length() - 4);
    }

    static void validate(Details d) {
        if (d == null) return;
        if (d.idType() != null && !d.idType().isBlank() && !ID_TYPES.contains(d.idType())) {
            throw new BusinessLogicException("Choose the ID type from the list");
        }
        String id = d.idNumber() == null ? null : d.idNumber().replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        if (id != null && !id.isEmpty() && !id.contains("•")) {
            if ("AADHAAR".equals(d.idType()) && !id.matches("\\d{12}")) throw new BusinessLogicException("An Aadhaar number has 12 digits");
            if ("PAN".equals(d.idType()) && !id.matches("[A-Z]{5}\\d{4}[A-Z]")) throw new BusinessLogicException("A PAN looks like ABCDE1234F");
        }
        if (d.bloodGroup() != null && !d.bloodGroup().isBlank() && !BLOOD.contains(d.bloodGroup().trim().toUpperCase(Locale.ROOT))) {
            throw new BusinessLogicException("Blood group should be one of A+, A-, B+, B-, AB+, AB-, O+, O-");
        }
        String ph = d.emergencyPhone();
        if (ph != null && !ph.isBlank() && !PersonalData.isMasked(ph) && ph.replaceAll("\\D", "").replaceFirst("^91(?=\\d{10}$)", "").length() != 10) {
            throw new BusinessLogicException("The emergency phone should have 10 digits");
        }
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    /** The portal login that belongs to this staff member: the linked one, else the one with the same email. */
    Optional<AppUser> loginFor(StaffMember m) {
        StaffDetails d = detailsRepository.findById(m.getId()).orElse(null);
        if (d != null && d.getUserId() != null) {
            Optional<AppUser> linked = users.findById(d.getUserId()).filter(x -> x.getSchoolId() == null || x.getSchoolId().equals(m.getSchoolId()));
            if (linked.isPresent()) return linked;
        }
        if (m.getEmail() == null || m.getEmail().isBlank()) return Optional.empty();
        String email = m.getEmail().trim();
        Optional<AppUser> u = users.findByEmail(email.toLowerCase(Locale.ROOT));
        if (u.isEmpty()) u = users.findByEmail(email);
        return u.filter(x -> x.getSchoolId() == null || x.getSchoolId().equals(m.getSchoolId()));
    }

    @Transactional(readOnly = true)
    public StaffRecord get(UUID staffId) {
        StaffMember m = staffService.getStaffEntity(staffId);
        StaffDetails d = detailsRepository.findById(staffId).orElse(null);
        Details details = d == null ? null : new Details(d.getGender(), d.getBloodGroup(), d.getEmergencyName(),
            PersonalData.maskPhone(d.getEmergencyPhone()), d.getEmergencyRelation(), d.getIdType(), maskId(d.getIdNumber()));
        Optional<AppUser> login = loginFor(m);
        boolean teacher = login.map(u -> u.hasRole(UserRole.TEACHER)).orElse(false);
        List<ClassRef> cls = teacher ? accessAdmin.getTeacherClasses(login.get().getId()) : List.of();
        return new StaffRecord(staffId, details,
            login.map(u -> new Login(u.getId(), u.getEmail(), ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim(),
                u.getRoles().stream().map(Enum::name).sorted().toList(), d != null && u.getId().equals(d.getUserId()))).orElse(null),
            cls, subjectRefs(m.getSchoolId(), d == null ? null : d.getSubjectIds()), teacher);
    }

    private List<SubjectRef> subjectRefs(UUID schoolId, String ids) {
        if (ids == null || ids.isBlank()) return List.of();
        Set<UUID> want = Arrays.stream(ids.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(UUID::fromString).collect(Collectors.toSet());
        Map<UUID, String> classNames = classes.findBySchoolId(schoolId).stream().collect(Collectors.toMap(AcademicClass::getId, AcademicClass::getName, (a, b) -> a));
        return subjects.findAllById(want).stream()
            .map(s -> new SubjectRef(s.getId(), s.getName(), s.getClassId() == null ? null : classNames.get(s.getClassId())))
            .sorted(Comparator.comparing((SubjectRef r) -> r.className() == null ? "" : r.className()).thenComparing(SubjectRef::name))
            .toList();
    }

    public StaffRecord update(UUID staffId, UpdateRequest req) {
        StaffMember m = staffService.getStaffEntity(staffId);
        if (req == null) throw new BusinessLogicException("Nothing to save");
        validate(req.details());
        StaffDetails d = detailsRepository.findById(staffId).orElseGet(() -> new StaffDetails(staffId));
        Details in = req.details();
        if (in != null) {
            if (in.gender() != null) d.setGender(blank(in.gender()));
            if (in.bloodGroup() != null) d.setBloodGroup(blank(in.bloodGroup()) == null ? null : in.bloodGroup().trim().toUpperCase(Locale.ROOT));
            if (in.emergencyName() != null) d.setEmergencyName(blank(in.emergencyName()));
            if (in.emergencyPhone() != null && !PersonalData.isMasked(in.emergencyPhone())) {
                String p = in.emergencyPhone().replaceAll("\\D", "").replaceFirst("^91(?=\\d{10}$)", "");
                d.setEmergencyPhone(p.isEmpty() ? null : p);
            }
            if (in.emergencyRelation() != null) d.setEmergencyRelation(blank(in.emergencyRelation()));
            if (in.idType() != null) d.setIdType(blank(in.idType()));
            if (in.idNumber() != null && !in.idNumber().contains("•")) {
                String id = in.idNumber().replaceAll("\\s", "").toUpperCase(Locale.ROOT);
                d.setIdNumber(id.isEmpty() ? null : id);
            }
        }
        if (req.subjectIds() != null) {
            Set<UUID> ids = new LinkedHashSet<>(req.subjectIds());
            List<AcademicSubject> found = subjects.findAllById(ids);
            if (found.size() != ids.size() || found.stream().anyMatch(s -> !m.getSchoolId().equals(s.getSchoolId()))) {
                throw new BusinessLogicException("One of the subjects is not in this school");
            }
            d.setSubjectIds(ids.isEmpty() ? null : ids.stream().map(UUID::toString).collect(Collectors.joining(",")));
        }
        if (Boolean.TRUE.equals(req.unlinkLogin())) {
            d.setUserId(null);
        } else if (req.userId() != null) {
            AppUser u = users.findById(req.userId()).orElseThrow(() -> new BusinessLogicException("That login does not exist"));
            if (u.getSchoolId() == null || !u.getSchoolId().equals(m.getSchoolId())) {
                throw new BusinessLogicException("That login does not belong to this school");
            }
            if (detailsRepository.existsByUserIdAndStaffIdNot(u.getId(), staffId)) {
                throw new BusinessLogicException("That login is already linked to another staff member");
            }
            d.setUserId(u.getId());
            if (activityLog != null) {
                activityLog.recordByCurrentUser(m.getSchoolId(), "STAFF_LOGIN_LINKED", "STAFF", staffId, Map.of("userId", u.getId().toString()));
            }
        }
        d.setUpdatedAt(java.time.LocalDateTime.now());
        detailsRepository.saveAndFlush(d);

        if (req.classIds() != null) {
            AppUser login = loginFor(m).filter(u -> u.hasRole(UserRole.TEACHER)).orElseThrow(() -> new BusinessLogicException(
                "Classes are given to a teacher's login. Create a Teacher login with " + (m.getEmail() == null ? "this person's email" : m.getEmail())
                    + " in User Management first."));
            accessAdmin.setTeacherClasses(login.getId(), new TeacherClassesRequest(req.classIds()));
        }
        return get(staffId);
    }

    /* ------------------------------------------------------------ documents */

    public DocumentView addDocument(UUID staffId, String type, String fileName, String storedUrl, String remarks, UUID by) {
        StaffMember m = staffService.getStaffEntity(staffId);
        if (type == null || type.isBlank()) throw new BusinessLogicException("Choose the document type");
        StaffDocument doc = documentRepository.save(new StaffDocument(staffId, m.getSchoolId(), type.trim(), fileName, storedUrl, blank(remarks), by));
        if (activityLog != null) {
            activityLog.recordByCurrentUser(m.getSchoolId(), "STAFF_DOCUMENT_ADDED", "STAFF", staffId, Map.of("type", doc.getDocumentType()));
        }
        return view(doc);
    }

    @Transactional(readOnly = true)
    public List<DocumentView> documents(UUID staffId) {
        staffService.getStaffEntity(staffId);
        return documentRepository.findByStaffIdOrderByUploadedAtDesc(staffId).stream().map(StaffRecordService::view).toList();
    }

    @Transactional(readOnly = true)
    public StaffDocument document(UUID staffId, UUID documentId) {
        staffService.getStaffEntity(staffId);
        return documentRepository.findById(documentId).filter(d -> d.getStaffId().equals(staffId))
            .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
    }

    public void deleteDocument(UUID staffId, UUID documentId) {
        StaffDocument d = document(staffId, documentId);
        documentRepository.delete(d);
        if (activityLog != null) {
            activityLog.recordByCurrentUser(d.getSchoolId(), "STAFF_DOCUMENT_DELETED", "STAFF", staffId, Map.of("type", d.getDocumentType()));
        }
    }

    public UUID schoolOf(UUID staffId) {
        return staffService.getStaffEntity(staffId).getSchoolId();
    }

    private static DocumentView view(StaffDocument d) {
        return new DocumentView(d.getId(), d.getDocumentType(), d.getFileName(), d.getRemarks(), d.getUploadedAt());
    }
}

package com.mgps.dailylife;

import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.access.AccessScopeService;
import com.mgps.access.ParentStudentLink;
import com.mgps.access.ParentStudentLinkRepository;
import com.mgps.access.TeacherClassAssignment;
import com.mgps.access.TeacherClassAssignmentRepository;
import com.mgps.audit.ActivityLogService;
import com.mgps.calendar.SchoolCalendarService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.service.AnnouncementService;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.dailylife.DailyDtos.*;
import com.mgps.privacy.PersonalData;
import com.mgps.storage.FileStorageService;
import com.mgps.student.entity.AttendanceStatus;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentAttendance;
import com.mgps.student.entity.StudentDetails;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentDetailsRepository;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The play-school day: the teacher's diary for each child (mood, meals, nap, health, a note,
 * a photo), class photo updates, homework, and who collected the child at the gate. Parents
 * read their own child's day in the app and are told when something is added.
 */
@Service
@Transactional
public class DailyLifeService {

    static final String PHOTO_CATEGORY = "daily-photos";
    static final Set<String> MOODS = Set.of("HAPPY", "CALM", "TIRED", "UPSET", "UNWELL");
    static final Set<String> MEALS = Set.of("ALL", "MOST", "SOME", "NONE");
    static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    static final Set<UserRole> LEADS = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL);
    static final Set<UserRole> GATE = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL, UserRole.TEACHER, UserRole.STAFF);
    static final Set<UserRole> SCHOOL_READERS = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL, UserRole.TEACHER,
        UserRole.STAFF, UserRole.ACCOUNTANT, UserRole.SUPER_ADMIN);
    static final int MAX_PHOTOS = 6;
    static final int HOMEWORK_DAYS = 45;
    static final BigDecimal FEVER = new BigDecimal("37.8");

    private final DiaryRepository diary;
    private final ClassUpdateRepository updates;
    private final ClassUpdatePhotoRepository photos;
    private final HomeworkRepository homework;
    private final HomeworkDoneRepository homeworkDone;
    private final PickupLogRepository pickups;
    private final SchoolOptionsRepository options;
    private final StudentRepository students;
    private final StudentDetailsRepository details;
    private final StudentAttendanceRepository attendance;
    private final ParentStudentLinkRepository parentLinks;
    private final TeacherClassAssignmentRepository teacherClasses;
    private final AcademicClassRepository classes;
    private final AppUserRepository users;
    private final AccessScopeService accessScope;
    private final TenantGuard tenantGuard;
    private final NotificationService notifications;
    private final ActivityLogService activityLog;
    private final SchoolCalendarService calendar;

    @Autowired(required = false)
    private FileStorageService files;

    public DailyLifeService(DiaryRepository diary, ClassUpdateRepository updates, ClassUpdatePhotoRepository photos,
                            HomeworkRepository homework, HomeworkDoneRepository homeworkDone, PickupLogRepository pickups,
                            SchoolOptionsRepository options, StudentRepository students, StudentDetailsRepository details,
                            StudentAttendanceRepository attendance, ParentStudentLinkRepository parentLinks,
                            TeacherClassAssignmentRepository teacherClasses, AcademicClassRepository classes,
                            AppUserRepository users, AccessScopeService accessScope, TenantGuard tenantGuard,
                            NotificationService notifications, ActivityLogService activityLog, SchoolCalendarService calendar) {
        this.diary = diary;
        this.updates = updates;
        this.photos = photos;
        this.homework = homework;
        this.homeworkDone = homeworkDone;
        this.pickups = pickups;
        this.options = options;
        this.students = students;
        this.details = details;
        this.attendance = attendance;
        this.parentLinks = parentLinks;
        this.teacherClasses = teacherClasses;
        this.classes = classes;
        this.users = users;
        this.accessScope = accessScope;
        this.tenantGuard = tenantGuard;
        this.notifications = notifications;
        this.activityLog = activityLog;
        this.calendar = calendar;
    }

    // ================================================================ diary

    @Transactional(readOnly = true)
    public ClassSheet sheet(UUID classId, LocalDate date) {
        AcademicClass cls = readableClass(classId);
        LocalDate day = date == null ? today() : date;
        List<Student> kids = enrolled(classId);
        List<UUID> ids = kids.stream().map(Student::getId).toList();
        Map<UUID, DiaryEntry> byStudent = ids.isEmpty() ? Map.of() : diary.findByStudentIdInAndDiaryDate(ids, day).stream()
            .collect(Collectors.toMap(DiaryEntry::getStudentId, Function.identity(), (a, b) -> a));
        Map<UUID, AttendanceStatus> marks = attendanceOn(ids, day);
        List<SheetRow> rows = kids.stream().map(s -> new SheetRow(s.getId(), name(s), s.getAdmissionNumber(),
            marks.get(s.getId()) == null ? null : marks.get(s.getId()).name(), view(byStudent.get(s.getId())))).toList();
        return new ClassSheet(classId, cls.getName(), day, closedReason(cls.getSchoolId(), day), byStudent.size(), rows);
    }

    /** Saves the whole class at once. A child's first entry of the day tells their parents. */
    public ClassSheet save(DiarySave req) {
        if (req == null || req.classId() == null) throw new BusinessLogicException("Choose a class");
        AcademicClass cls = writableClass(req.classId());
        LocalDate day = req.date() == null ? today() : req.date();
        if (day.isAfter(today())) throw new BusinessLogicException("The diary can't be written for a day that hasn't come yet");
        if (day.isBefore(today().minusDays(7))) throw new BusinessLogicException("Diary entries older than a week can't be changed");
        Map<UUID, Student> kids = enrolled(req.classId()).stream().collect(Collectors.toMap(Student::getId, Function.identity()));
        UUID me = accessScope.currentUserId();
        List<Student> newlyWritten = new ArrayList<>();
        for (DiaryInput in : req.entries() == null ? List.<DiaryInput>of() : req.entries()) {
            Student s = kids.get(in.studentId());
            if (s == null) throw new BusinessLogicException("A child in the diary is not in " + cls.getName());
            DiaryInput clean = clean(in);
            Optional<DiaryEntry> existing = diary.findByStudentIdAndDiaryDate(s.getId(), day);
            DiaryEntry e = existing.orElseGet(() -> new DiaryEntry(cls.getSchoolId(), s.getId(), cls.getId(), day, me));
            e.fill(clean, me);
            if (e.isEmpty()) {
                existing.ifPresent(diary::delete);
                continue;
            }
            diary.save(e);
            if (existing.isEmpty() && day.equals(today())) newlyWritten.add(s);
            if (clean.temperature() != null && clean.temperature().compareTo(FEVER) >= 0) {
                alertParents(s, "Health note: " + s.getFirstName() + " has a temperature of " + clean.temperature() + " °C",
                    "Recorded by the class teacher today. Please call the school if you'd like to collect " + s.getFirstName() + " early.",
                    "HEALTH", "/my-child/today");
            }
        }
        for (Student s : newlyWritten) {
            alertParents(s, s.getFirstName() + "'s day at school", "The teacher has written today's diary: meals, nap and a note.",
                "DIARY", "/my-child/today");
        }
        activityLog.recordByCurrentUser(cls.getSchoolId(), "DIARY_SAVED", "ACADEMIC_CLASS", cls.getId(),
            Map.of("date", day.toString(), "entries", req.entries() == null ? 0 : req.entries().size()));
        return sheet(cls.getId(), day);
    }

    public DiaryView setPhoto(UUID studentId, LocalDate date, PhotoUpload upload) {
        Student s = student(studentId);
        AcademicClass cls = writableClass(s.getClassId());
        LocalDate day = date == null ? today() : date;
        if (day.isAfter(today()) || day.isBefore(today().minusDays(7))) throw new BusinessLogicException("Photos can be added for the last week only");
        String ref = storePhoto(s.getSchoolId(), upload == null ? null : upload.dataUrl());
        UUID me = accessScope.currentUserId();
        DiaryEntry e = diary.findByStudentIdAndDiaryDate(s.getId(), day)
            .orElseGet(() -> new DiaryEntry(s.getSchoolId(), s.getId(), cls.getId(), day, me));
        deleteAfterCommit(e.getPhotoRef());
        e.setPhotoRef(ref);
        return view(diary.save(e));
    }

    public void removePhoto(UUID studentId, LocalDate date) {
        Student s = student(studentId);
        writableClass(s.getClassId());
        diary.findByStudentIdAndDiaryDate(s.getId(), date).ifPresent(e -> {
            deleteAfterCommit(e.getPhotoRef());
            e.setPhotoRef(null);
            if (e.isEmpty()) diary.delete(e);
            else diary.save(e);
        });
    }

    @Transactional(readOnly = true)
    public String diaryPhoto(UUID studentId, LocalDate date) {
        Student s = student(studentId);
        requireCanReadChild(s);
        return diary.findByStudentIdAndDiaryDate(s.getId(), date).map(DiaryEntry::getPhotoRef)
            .orElseThrow(() -> new ResourceNotFoundException("No photo for this day"));
    }

    // ================================================================ parent's view of the day

    @Transactional(readOnly = true)
    public DayView day(UUID studentId, LocalDate date) {
        Student s = student(studentId);
        requireCanReadChild(s);
        LocalDate day = date == null ? today() : date;
        String className = s.getClassId() == null ? null : classes.findById(s.getClassId()).map(AcademicClass::getName).orElse(null);
        SchoolCalendarService.DayInfo info = calendar.day(s.getSchoolId(), day);
        AttendanceStatus mark = attendanceOn(List.of(s.getId()), day).get(s.getId());
        List<UpdateView> ups = s.getClassId() == null ? List.of() : updateViews(
            updates.findByClassIdAndUpdateDateBetweenOrderByUpdateDateDescCreatedAtDesc(s.getClassId(), day, day));
        List<HomeworkView> hw = s.getClassId() == null ? List.of() : homeworkViews(
            homework.findByClassIdOrderByAssignedOnDescCreatedAtDesc(s.getClassId()).stream()
                .filter(h -> h.getAssignedOn().equals(day)).toList(), s.getId());
        List<PickupView> collected = pickupViews(pickups.findByStudentIdAndPickupDateOrderByPickedAtDesc(s.getId(), day));
        return new DayView(s.getId(), name(s), className, day, !info.open(), info.reason(),
            mark == null ? null : mark.name(), view(diary.findByStudentIdAndDiaryDate(s.getId(), day).orElse(null)),
            ups, hw, collected);
    }

    @Transactional(readOnly = true)
    public List<HomeworkView> childHomework(UUID studentId) {
        Student s = student(studentId);
        requireCanReadChild(s);
        if (s.getClassId() == null) return List.of();
        LocalDate since = today().minusDays(HOMEWORK_DAYS);
        return homeworkViews(homework.findByClassIdOrderByAssignedOnDescCreatedAtDesc(s.getClassId()).stream()
            .filter(h -> !h.getAssignedOn().isBefore(since)).toList(), s.getId());
    }

    /** Parents tick homework off for their own child. */
    public HomeworkView markDone(UUID studentId, UUID homeworkId, boolean done) {
        Student s = student(studentId);
        AccessScopeService.Scope scope = accessScope.currentScope();
        if (!scope.studentIds().contains(s.getId())) throw new AccessDeniedException("Only the child's parent marks homework done");
        Homework h = homework.findById(homeworkId).filter(x -> x.getClassId().equals(s.getClassId()))
            .orElseThrow(() -> new ResourceNotFoundException("Homework not found"));
        HomeworkDone.Key key = new HomeworkDone.Key(h.getId(), s.getId());
        if (done && !homeworkDone.existsById(key)) homeworkDone.save(new HomeworkDone(h.getId(), s.getId(), accessScope.currentUserId()));
        if (!done) homeworkDone.deleteById(key);
        return homeworkViews(List.of(h), s.getId()).get(0);
    }

    // ================================================================ class photo updates

    @Transactional(readOnly = true)
    public List<UpdateView> listUpdates(UUID classId, LocalDate from, LocalDate to) {
        readableClass(classId);
        LocalDate end = to == null ? today() : to;
        LocalDate start = from == null ? end.minusDays(30) : from;
        return updateViews(updates.findByClassIdAndUpdateDateBetweenOrderByUpdateDateDescCreatedAtDesc(classId, start, end));
    }

    public UpdateView postUpdate(UpdateInput in) {
        if (in == null || in.classId() == null) throw new BusinessLogicException("Choose a class");
        AcademicClass cls = writableClass(in.classId());
        String title = required(in.title(), "Title", 200);
        String body = trim(in.body());
        if (body != null && body.length() > 2000) throw new BusinessLogicException("The description is too long (at most 2000 characters)");
        List<String> dataUrls = in.photos() == null ? List.of() : in.photos().stream().filter(p -> p != null && !p.isBlank()).toList();
        if (dataUrls.size() > MAX_PHOTOS) throw new BusinessLogicException("Add at most " + MAX_PHOTOS + " photos to one update");
        LocalDate day = in.date() == null ? today() : in.date();
        if (day.isAfter(today())) throw new BusinessLogicException("An update can't be dated in the future");
        ClassUpdate u = updates.save(new ClassUpdate(cls.getSchoolId(), cls.getId(), day, title, body, accessScope.currentUserId()));
        int pos = 0;
        for (String d : dataUrls) photos.save(new ClassUpdatePhoto(u.getId(), storePhoto(cls.getSchoolId(), d), pos++));
        String what = dataUrls.isEmpty() ? "" : " (" + dataUrls.size() + (dataUrls.size() == 1 ? " photo)" : " photos)");
        for (UUID parent : parentsOfClass(cls.getId())) {
            notifications.notify(new NotificationMessage(cls.getSchoolId(), parent, cls.getName() + ": " + title + what,
                body != null ? preview(body) : "See what the class did today.", "PHOTOS", "/my-child/today"));
        }
        activityLog.recordByCurrentUser(cls.getSchoolId(), "CLASS_UPDATE_POSTED", "CLASS_UPDATE", u.getId(),
            Map.of("classId", cls.getId().toString(), "photos", dataUrls.size()));
        return updateViews(List.of(u)).get(0);
    }

    public void deleteUpdate(UUID updateId) {
        ClassUpdate u = updates.findById(updateId).orElseThrow(() -> new ResourceNotFoundException("Update not found"));
        writableClass(u.getClassId());
        if (!canDelete(u.getCreatedBy())) throw new AccessDeniedException("Only the person who posted it, or the admin, can delete it");
        List<ClassUpdatePhoto> pics = photos.findByUpdateId(u.getId());
        pics.forEach(p -> deleteAfterCommit(p.getFileRef()));
        photos.deleteAll(pics);
        updates.delete(u);
        activityLog.recordByCurrentUser(u.getSchoolId(), "CLASS_UPDATE_DELETED", "CLASS_UPDATE", u.getId(), Map.of());
    }

    @Transactional(readOnly = true)
    public String updatePhoto(UUID updateId, UUID photoId) {
        ClassUpdate u = updates.findById(updateId).orElseThrow(() -> new ResourceNotFoundException("Update not found"));
        tenantGuard.assertSchoolAccessible(u.getSchoolId());
        if (!canReadClass(u.getClassId())) throw new AccessDeniedException("This class is not yours to see");
        return photos.findById(photoId).filter(p -> p.getUpdateId().equals(u.getId())).map(ClassUpdatePhoto::getFileRef)
            .orElseThrow(() -> new ResourceNotFoundException("Photo not found"));
    }

    // ================================================================ homework

    @Transactional(readOnly = true)
    public List<HomeworkView> listHomework(UUID classId) {
        readableClass(classId);
        LocalDate since = today().minusDays(HOMEWORK_DAYS);
        return homeworkViews(homework.findByClassIdOrderByAssignedOnDescCreatedAtDesc(classId).stream()
            .filter(h -> !h.getAssignedOn().isBefore(since)).toList(), null);
    }

    public HomeworkView createHomework(HomeworkInput in) {
        if (in == null || in.classId() == null) throw new BusinessLogicException("Choose a class");
        AcademicClass cls = writableClass(in.classId());
        Homework h = new Homework(cls.getSchoolId(), cls.getId(), accessScope.currentUserId());
        apply(h, in);
        homework.save(h);
        for (UUID parent : parentsOfClass(cls.getId())) {
            notifications.notify(new NotificationMessage(cls.getSchoolId(), parent, "Homework for " + cls.getName() + ": " + h.getTitle(),
                (h.getDueOn() != null ? "Bring it by " + h.getDueOn() + ". " : "") + (h.getDetails() != null ? preview(h.getDetails()) : ""),
                "HOMEWORK", "/my-child/homework"));
        }
        activityLog.recordByCurrentUser(cls.getSchoolId(), "HOMEWORK_SET", "HOMEWORK", h.getId(), Map.of("classId", cls.getId().toString()));
        return homeworkViews(List.of(h), null).get(0);
    }

    public HomeworkView updateHomework(UUID id, HomeworkInput in) {
        Homework h = homework.findById(id).orElseThrow(() -> new ResourceNotFoundException("Homework not found"));
        writableClass(h.getClassId());
        if (in == null) throw new BusinessLogicException("Nothing to change");
        apply(h, in);
        return homeworkViews(List.of(homework.save(h)), null).get(0);
    }

    public void deleteHomework(UUID id) {
        Homework h = homework.findById(id).orElseThrow(() -> new ResourceNotFoundException("Homework not found"));
        writableClass(h.getClassId());
        homeworkDone.deleteAll(homeworkDone.findByHomeworkIdIn(List.of(h.getId())));
        deleteAfterCommit(h.getAttachmentRef());
        homework.delete(h);
        activityLog.recordByCurrentUser(h.getSchoolId(), "HOMEWORK_DELETED", "HOMEWORK", h.getId(), Map.of());
    }

    @Transactional(readOnly = true)
    public Homework homeworkFile(UUID id) {
        Homework h = homework.findById(id).filter(x -> x.getAttachmentRef() != null)
            .orElseThrow(() -> new ResourceNotFoundException("File not found"));
        tenantGuard.assertSchoolAccessible(h.getSchoolId());
        if (!canReadClass(h.getClassId())) throw new AccessDeniedException("This class is not yours to see");
        return h;
    }

    private void apply(Homework h, HomeworkInput in) {
        String title = required(in.title(), "Title", 200);
        String details = trim(in.details());
        if (details != null && details.length() > 4000) throw new BusinessLogicException("The details are too long (at most 4000 characters)");
        LocalDate assigned = in.assignedOn() == null ? (h.getAssignedOn() == null ? today() : h.getAssignedOn()) : in.assignedOn();
        if (in.dueOn() != null && in.dueOn().isBefore(assigned)) throw new BusinessLogicException("The due date is before the day it was set");
        h.update(title, details, assigned, in.dueOn());
        boolean replacing = in.attachment() != null && in.attachment().dataUrl() != null && !in.attachment().dataUrl().isBlank();
        if (Boolean.TRUE.equals(in.removeAttachment()) || replacing) {
            deleteAfterCommit(h.getAttachmentRef());
            h.attach(null, null);
        }
        if (replacing) {
            h.attach(AnnouncementService.storeFile(files, h.getSchoolId(), in.attachment()), AnnouncementService.cleanName(in.attachment().name()));
        }
    }

    // ================================================================ pickup at the gate

    @Transactional(readOnly = true)
    public List<ChildHit> searchChildren(UUID schoolId, String q) {
        requireGate(schoolId);
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        if (needle.length() < 2) return List.of();
        LocalDate day = today();
        List<Student> hits = activeStudents(schoolId).stream()
            .filter(s -> name(s).toLowerCase(Locale.ROOT).contains(needle)
                || (s.getAdmissionNumber() != null && s.getAdmissionNumber().toLowerCase(Locale.ROOT).contains(needle)))
            .sorted(Comparator.comparing(this::name, String.CASE_INSENSITIVE_ORDER)).limit(20).toList();
        return hits(hits, day);
    }

    @Transactional(readOnly = true)
    public PickupCard card(UUID studentId) {
        Student s = student(studentId);
        requireGate(s.getSchoolId());
        LocalDate day = today();
        AttendanceStatus mark = attendanceOn(List.of(s.getId()), day).get(s.getId());
        String className = s.getClassId() == null ? null : classes.findById(s.getClassId()).map(AcademicClass::getName).orElse(null);
        return new PickupCard(s.getId(), name(s), className, s.getAdmissionNumber(), mark == null ? null : mark.name(),
            approved(s), pickupViews(pickups.findByStudentIdAndPickupDateOrderByPickedAtDesc(s.getId(), day)));
    }

    /**
     * Records who took the child home. The school decides whether that person is on the
     * child's approved list; someone who isn't needs a note, and the admin and principal are told.
     */
    public PickupView recordPickup(PickupInput in) {
        if (in == null || in.studentId() == null) throw new BusinessLogicException("Choose the child");
        Student s = student(in.studentId());
        requireGate(s.getSchoolId());
        String by = required(in.collectedBy(), "Who collected the child", 160);
        String relation = trim(in.relation());
        if (relation != null && relation.length() > 60) relation = relation.substring(0, 60);
        String note = trim(in.note());
        if (note != null && note.length() > 500) throw new BusinessLogicException("The note is too long (at most 500 characters)");
        boolean ok = PickupList.isApproved(approved(s), by);
        if (!ok && note == null) {
            throw new BusinessLogicException(by + " is not on " + s.getFirstName() + "'s pickup list. Add a note: who confirmed it with the parent?");
        }
        UUID me = accessScope.currentUserId();
        String myName = users.findById(me).map(AppUser::getDisplayName).orElse("School");
        PickupLog log = pickups.save(new PickupLog(s.getSchoolId(), s.getId(), s.getClassId(), LocalDateTime.now(), by, relation, ok, note, me, myName));
        String time = log.getPickedAt().toLocalTime().withSecond(0).withNano(0).toString();
        alertParents(s, s.getFirstName() + " was collected at " + time,
            "Collected by " + by + (relation != null ? " (" + relation + ")" : "") + (ok ? "." : ". This person is not on your pickup list; the school noted: " + note),
            "PICKUP", "/my-child/today");
        if (!ok) {
            for (AppUser lead : users.findBySchoolId(s.getSchoolId())) {
                if (lead.getRoles().stream().noneMatch(LEADS::contains) || lead.getId().equals(me)) continue;
                notifications.notify(new NotificationMessage(s.getSchoolId(), lead.getId(),
                    "Pickup not on the list: " + name(s), by + " collected " + s.getFirstName() + " at " + time + ". Recorded by " + myName + ": " + note,
                    "PICKUP", "/daily/gate"));
            }
            activityLog.recordByCurrentUser(s.getSchoolId(), "PICKUP_UNAUTHORISED", "STUDENT", s.getId(), Map.of("collectedBy", by, "note", note));
        } else {
            activityLog.recordByCurrentUser(s.getSchoolId(), "PICKUP_RECORDED", "STUDENT", s.getId(), Map.of("collectedBy", by));
        }
        return pickupViews(List.of(log)).get(0);
    }

    /** Today at the gate: who has gone home, and who was in school and is still waiting. */
    @Transactional(readOnly = true)
    public GateDay gate(UUID schoolId, UUID classId, LocalDate date) {
        requireGate(schoolId);
        LocalDate day = date == null ? today() : date;
        List<PickupLog> logs = pickups.findBySchoolIdAndPickupDateOrderByPickedAtDesc(schoolId, day).stream()
            .filter(l -> classId == null || classId.equals(l.getClassId())).toList();
        List<Student> kids = activeStudents(schoolId).stream().filter(s -> classId == null || classId.equals(s.getClassId())).toList();
        Map<UUID, AttendanceStatus> marks = attendanceOn(kids.stream().map(Student::getId).toList(), day);
        Set<UUID> gone = logs.stream().map(PickupLog::getStudentId).collect(Collectors.toSet());
        List<Student> present = kids.stream().filter(s -> com.mgps.student.attendance.AttendanceRules.cameToSchool(marks.get(s.getId()))).toList();
        List<Student> waiting = present.stream().filter(s -> !gone.contains(s.getId()))
            .sorted(Comparator.comparing(this::name, String.CASE_INSENSITIVE_ORDER)).toList();
        return new GateDay(day, present.size(), gone.size(), (int) logs.stream().filter(l -> !l.isAuthorised()).count(),
            pickupViews(logs), hits(waiting, day));
    }

    // ================================================================ school options

    @Transactional(readOnly = true)
    public Options options(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        return new Options(options.findById(schoolId).map(SchoolOptions::isShowHouses).orElse(true));
    }

    public Options saveOptions(UUID schoolId, Options in) {
        tenantGuard.assertSchoolAccessible(schoolId);
        AccessScopeService.Scope scope = accessScope.currentScope();
        if (!scope.hasRole(UserRole.SCHOOL_ADMIN) && !scope.hasRole(UserRole.PRINCIPAL) && !scope.hasRole(UserRole.SUPER_ADMIN)) {
            throw new AccessDeniedException("Only the school admin or principal changes school options");
        }
        SchoolOptions o = options.findById(schoolId).orElseGet(() -> new SchoolOptions(schoolId));
        o.setShowHouses(in == null || in.showHouses());
        options.save(o);
        activityLog.recordByCurrentUser(schoolId, "SCHOOL_OPTIONS_CHANGED", "SCHOOL", schoolId, Map.of("showHouses", o.isShowHouses()));
        return new Options(o.isShowHouses());
    }

    // ================================================================ rules

    /** Admin and principal write for any class; a teacher only for a class they are assigned to. */
    static boolean canWrite(AccessScopeService.Scope scope, boolean assignedToClass) {
        if (scope.roles() == null) return false;
        if (scope.unrestricted() && scope.roles().stream().anyMatch(LEADS::contains)) return true;
        return scope.hasRole(UserRole.TEACHER) && assignedToClass;
    }

    /** School staff see any class; teachers their classes; parents only through their child's pages. */
    static boolean canReadClassAsSchool(AccessScopeService.Scope scope, UUID classId) {
        if (scope.roles() == null || scope.roles().stream().noneMatch(SCHOOL_READERS::contains)) return false;
        return scope.unrestricted() || scope.canSeeClass(classId);
    }

    static boolean canWorkGate(AccessScopeService.Scope scope) {
        return scope.roles() != null && scope.roles().stream().anyMatch(GATE::contains);
    }

    static DiaryInput clean(DiaryInput in) {
        String mood = code(in.mood(), MOODS, "mood");
        BigDecimal t = in.temperature();
        if (t != null && (t.compareTo(new BigDecimal("34")) < 0 || t.compareTo(new BigDecimal("43")) > 0)) {
            throw new BusinessLogicException("Temperature should be in °C, between 34 and 43");
        }
        if (in.napFrom() != null && in.napTo() != null && in.napTo().isBefore(in.napFrom())) {
            throw new BusinessLogicException("The nap ends before it starts");
        }
        return new DiaryInput(in.studentId(), mood, code(in.breakfast(), MEALS, "breakfast"), code(in.lunch(), MEALS, "lunch"),
            code(in.snack(), MEALS, "snack"), in.napFrom(), in.napTo(), cap(in.napNote(), 200), t, cap(in.medicine(), 300),
            cap(in.healthNote(), 500), cap(in.teacherNote(), 2000));
    }

    private static String code(String value, Set<String> allowed, String what) {
        String v = trim(value);
        if (v == null) return null;
        v = v.toUpperCase(Locale.ROOT);
        if (!allowed.contains(v)) throw new BusinessLogicException("Unknown " + what + ": " + value);
        return v;
    }

    private AcademicClass readableClass(UUID classId) {
        if (classId == null) throw new BusinessLogicException("Choose a class");
        AcademicClass cls = classes.findById(classId).orElseThrow(() -> new ResourceNotFoundException("Class not found"));
        tenantGuard.assertSchoolAccessible(cls.getSchoolId());
        if (!canReadClassAsSchool(accessScope.currentScope(), classId)) throw new AccessDeniedException("This class is not yours to see");
        return cls;
    }

    private AcademicClass writableClass(UUID classId) {
        if (classId == null) throw new BusinessLogicException("The child is not in a class yet");
        AcademicClass cls = classes.findById(classId).orElseThrow(() -> new ResourceNotFoundException("Class not found"));
        tenantGuard.assertSchoolAccessible(cls.getSchoolId());
        if (!canWrite(accessScope.currentScope(), isAssigned(classId))) {
            throw new AccessDeniedException("Only the class teacher, the principal or the admin writes for this class");
        }
        return cls;
    }

    private boolean isAssigned(UUID classId) {
        UUID me = accessScope.currentUserId();
        return me != null && teacherClasses.findByClassId(classId).stream().anyMatch(t -> me.equals(t.getTeacherUserId()));
    }

    /** Readers of a class's content: school staff for the class, or a parent with a child in it. */
    private boolean canReadClass(UUID classId) {
        AccessScopeService.Scope scope = accessScope.currentScope();
        if (canReadClassAsSchool(scope, classId)) return true;
        if (!scope.isChildScoped()) return false;
        return students.findAllById(scope.studentIds()).stream().anyMatch(s -> classId.equals(s.getClassId()));
    }

    private void requireCanReadChild(Student s) {
        tenantGuard.assertSchoolAccessible(s.getSchoolId());
        AccessScopeService.Scope scope = accessScope.currentScope();
        if (scope.studentIds().contains(s.getId())) return;
        if (canReadClassAsSchool(scope, s.getClassId())) return;
        throw new AccessDeniedException("This child is not yours to see");
    }

    private void requireGate(UUID schoolId) {
        if (schoolId == null) throw new BusinessLogicException("Choose a school");
        tenantGuard.assertSchoolAccessible(schoolId);
        if (!canWorkGate(accessScope.currentScope())) throw new AccessDeniedException("For school staff at the gate");
    }

    private boolean canDelete(UUID author) {
        AccessScopeService.Scope scope = accessScope.currentScope();
        return Objects.equals(author, accessScope.currentUserId()) || scope.roles().stream().anyMatch(LEADS::contains);
    }

    // ================================================================ helpers

    private List<ApprovedPerson> approved(Student s) {
        List<ApprovedPerson> parents = new ArrayList<>();
        List<ParentStudentLink> links = parentLinks.findByStudentId(s.getId());
        Map<UUID, AppUser> byId = users.findAllById(links.stream().map(ParentStudentLink::getParentUserId).toList()).stream()
            .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        for (ParentStudentLink l : links) {
            AppUser u = byId.get(l.getParentUserId());
            if (u != null) parents.add(new ApprovedPerson(u.getDisplayName(), pretty(l.getRelationship()), null, "PARENT"));
        }
        if (s.getParentName() != null && !s.getParentName().isBlank()) {
            parents.add(new ApprovedPerson(s.getParentName().trim(), "Parent", mask(s.getParentPhone()), "PARENT"));
        }
        StudentDetails d = details.findById(s.getId()).orElse(null);
        ApprovedPerson g2 = d == null || d.getGuardian2Name() == null || d.getGuardian2Name().isBlank() ? null
            : new ApprovedPerson(d.getGuardian2Name().trim(), d.getGuardian2Relation(), mask(d.getGuardian2Phone()), "GUARDIAN");
        return PickupList.merge(parents, g2, d == null ? null : d.getPickupPeople());
    }

    private String storePhoto(UUID schoolId, String dataUrl) {
        if (dataUrl == null || dataUrl.isBlank()) throw new BusinessLogicException("Choose a photo");
        int comma = dataUrl.indexOf(',');
        String mime = dataUrl.startsWith("data:") && comma > 5 ? dataUrl.substring(5, comma).split(";")[0] : "";
        if (!IMAGE_TYPES.contains(mime)) throw new BusinessLogicException("Photos must be JPG, PNG or WebP");
        if (files == null) throw new BusinessLogicException("File storage is not available");
        return files.storeDataUrl(schoolId, PHOTO_CATEGORY, dataUrl);
    }

    /** Files go only once the database change has committed, so a rolled-back delete keeps its file. */
    private void deleteAfterCommit(String ref) {
        if (ref == null || files == null) return;
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        files.deleteReference(ref);
                    }
                });
        } else {
            files.deleteReference(ref);
        }
    }

    private void alertParents(Student s, String title, String body, String category, String link) {
        Set<UUID> to = parentLinks.findByStudentId(s.getId()).stream().map(ParentStudentLink::getParentUserId).collect(Collectors.toCollection(LinkedHashSet::new));
        for (UUID parent : to) notifications.notify(new NotificationMessage(s.getSchoolId(), parent, title, body, category, link));
    }

    private Set<UUID> parentsOfClass(UUID classId) {
        List<UUID> ids = enrolled(classId).stream().map(Student::getId).toList();
        if (ids.isEmpty()) return Set.of();
        return parentLinks.findByStudentIdIn(ids).stream().map(ParentStudentLink::getParentUserId).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private List<Student> enrolled(UUID classId) {
        return students.findByClassId(classId).stream().filter(DailyLifeService::isEnrolled)
            .sorted(Comparator.comparing(this::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    private List<Student> activeStudents(UUID schoolId) {
        return students.findBySchoolIdAndStatusIn(schoolId, List.of(StudentStatus.ACTIVE, StudentStatus.ADMITTED));
    }

    private static boolean isEnrolled(Student s) {
        return s.getStatus() == null || s.getStatus() == StudentStatus.ACTIVE || s.getStatus() == StudentStatus.ADMITTED;
    }

    private Map<UUID, AttendanceStatus> attendanceOn(List<UUID> ids, LocalDate day) {
        if (ids.isEmpty()) return Map.of();
        return attendance.findByStudentIdInAndAttendanceDate(ids, day).stream()
            .collect(Collectors.toMap(StudentAttendance::getStudentId, StudentAttendance::getStatus, (a, b) -> b));
    }

    private String closedReason(UUID schoolId, LocalDate day) {
        SchoolCalendarService.DayInfo info = calendar.day(schoolId, day);
        return info.open() ? null : (info.reason() == null ? "School closed" : info.reason());
    }

    private List<ChildHit> hits(List<Student> list, LocalDate day) {
        if (list.isEmpty()) return List.of();
        List<UUID> ids = list.stream().map(Student::getId).toList();
        Map<UUID, AttendanceStatus> marks = attendanceOn(ids, day);
        Set<UUID> gone = new HashSet<>();
        for (UUID id : ids) if (!pickups.findByStudentIdAndPickupDateOrderByPickedAtDesc(id, day).isEmpty()) gone.add(id);
        Map<UUID, String> classNames = classNames(list.stream().map(Student::getClassId).toList());
        return list.stream().map(s -> new ChildHit(s.getId(), name(s), classNames.get(s.getClassId()), s.getAdmissionNumber(),
            marks.get(s.getId()) == null ? null : marks.get(s.getId()).name(), gone.contains(s.getId()))).toList();
    }

    private Map<UUID, String> classNames(Collection<UUID> ids) {
        Set<UUID> distinct = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (distinct.isEmpty()) return Map.of();
        return classes.findAllById(distinct).stream().collect(Collectors.toMap(AcademicClass::getId, AcademicClass::getName, (a, b) -> a));
    }

    private List<UpdateView> updateViews(List<ClassUpdate> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, List<UUID>> pics = photos.findByUpdateIdInOrderByPosition(list.stream().map(ClassUpdate::getId).toList()).stream()
            .collect(Collectors.groupingBy(ClassUpdatePhoto::getUpdateId, Collectors.mapping(ClassUpdatePhoto::getId, Collectors.toList())));
        Map<UUID, String> authors = users.findAllById(list.stream().map(ClassUpdate::getCreatedBy).filter(Objects::nonNull).collect(Collectors.toSet()))
            .stream().collect(Collectors.toMap(AppUser::getId, AppUser::getDisplayName, (a, b) -> a));
        Map<UUID, String> classNames = classNames(list.stream().map(ClassUpdate::getClassId).toList());
        AccessScopeService.Scope scope = accessScope.currentScope();
        return list.stream().map(u -> new UpdateView(u.getId(), u.getClassId(), classNames.get(u.getClassId()), u.getUpdateDate(),
            u.getTitle(), u.getBody(), pics.getOrDefault(u.getId(), List.of()), authors.getOrDefault(u.getCreatedBy(), "Teacher"),
            u.getCreatedAt(), canWrite(scope, isAssignedSafe(u.getClassId())) && canDelete(u.getCreatedBy()))).toList();
    }

    private boolean isAssignedSafe(UUID classId) {
        AccessScopeService.Scope scope = accessScope.currentScope();
        return scope.hasRole(UserRole.TEACHER) && isAssigned(classId);
    }

    private List<HomeworkView> homeworkViews(List<Homework> list, UUID forStudent) {
        if (list.isEmpty()) return List.of();
        Map<UUID, Set<UUID>> doneBy = homeworkDone.findByHomeworkIdIn(list.stream().map(Homework::getId).toList()).stream()
            .collect(Collectors.groupingBy(HomeworkDone::getHomeworkId, Collectors.mapping(HomeworkDone::getStudentId, Collectors.toSet())));
        Map<UUID, String> classNames = classNames(list.stream().map(Homework::getClassId).toList());
        Map<UUID, Integer> sizes = new HashMap<>();
        AccessScopeService.Scope scope = accessScope.currentScope();
        return list.stream().map(h -> {
            Set<UUID> done = doneBy.getOrDefault(h.getId(), Set.of());
            int size = sizes.computeIfAbsent(h.getClassId(), c -> enrolled(c).size());
            boolean edit = forStudent == null && canWrite(scope, isAssignedSafe(h.getClassId()));
            return new HomeworkView(h.getId(), h.getClassId(), classNames.get(h.getClassId()), h.getTitle(), h.getDetails(),
                h.getAssignedOn(), h.getDueOn(), h.getAttachmentName(), forStudent == null ? null : done.contains(forStudent),
                done.size(), size, edit);
        }).toList();
    }

    private List<PickupView> pickupViews(List<PickupLog> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, Student> kids = students.findAllById(list.stream().map(PickupLog::getStudentId).collect(Collectors.toSet())).stream()
            .collect(Collectors.toMap(Student::getId, Function.identity()));
        Map<UUID, String> classNames = classNames(list.stream().map(PickupLog::getClassId).toList());
        return list.stream().map(l -> new PickupView(l.getId(), l.getStudentId(),
            kids.containsKey(l.getStudentId()) ? name(kids.get(l.getStudentId())) : "Child", classNames.get(l.getClassId()),
            l.getPickedAt(), l.getCollectedBy(), l.getRelation(), l.isAuthorised(), l.getNote(), l.getRecordedByName())).toList();
    }

    private static DiaryView view(DiaryEntry e) {
        if (e == null) return null;
        return new DiaryView(e.getStudentId(), e.getDiaryDate(), e.getMood(), e.getBreakfast(), e.getLunch(), e.getSnack(),
            e.getNapFrom(), e.getNapTo(), e.getNapNote(), e.getTemperature(), e.getMedicine(), e.getHealthNote(),
            e.getTeacherNote(), e.getPhotoRef() != null, e.getUpdatedAt());
    }

    private Student student(UUID id) {
        if (id == null) throw new BusinessLogicException("Choose the child");
        return students.findById(id).orElseThrow(() -> new ResourceNotFoundException("Child not found"));
    }

    private String name(Student s) {
        return (Objects.toString(s.getFirstName(), "") + " " + Objects.toString(s.getLastName(), "")).trim();
    }

    private static String mask(String phone) {
        return phone == null || phone.isBlank() ? null : PersonalData.maskPhone(phone.trim());
    }

    private static String pretty(String relation) {
        if (relation == null || relation.isBlank()) return "Parent";
        String r = relation.trim().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(r.charAt(0)) + r.substring(1);
    }

    static LocalDate today() {
        return LocalDate.now();
    }

    private static String preview(String body) {
        String one = body.replaceAll("\\s+", " ").trim();
        return one.length() > 160 ? one.substring(0, 157) + "…" : one;
    }

    private static String required(String value, String what, int max) {
        String v = trim(value);
        if (v == null) throw new BusinessLogicException(what + " is required");
        if (v.length() > max) throw new BusinessLogicException(what + " is too long (at most " + max + " characters)");
        return v;
    }

    private static String cap(String value, int max) {
        String v = trim(value);
        if (v == null) return null;
        if (v.length() > max) throw new BusinessLogicException("A note is too long (at most " + max + " characters)");
        return v;
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}

package com.mgps.timetable.builder;

import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.timetable.builder.TimetableRules.Booking;
import com.mgps.timetable.builder.TimetableRules.Slot;
import com.mgps.timetable.builder.TimetableRules.SlotInput;
import com.mgps.user.entity.UserRole;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Period-grid timetable for a branch (#59). Lives in the branch's own database; the request's tenant routing
 * picks it. Head teachers build it; teachers and parents read it.
 */
@Service
public class TimetableBuilderService {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    public static final String CATEGORY = "TIMETABLE";

    private final JdbcTemplate jdbc;
    private final AcademicYearRepository years;
    @Autowired(required = false) private NotificationService notifications;
    @Autowired(required = false) private com.mgps.access.AccessAdminService accessAdmin;

    public TimetableBuilderService(JdbcTemplate jdbc, AcademicYearRepository years) {
        this.jdbc = jdbc;
        this.years = years;
    }

    static LocalDate today() { return LocalDate.now(IST); }

    // ------------------------------------------------------------------ context

    private record Ctx(UUID schoolId, UUID userId, UUID yearId, String yearName, AuthenticatedUser user) {}

    private Ctx ctx() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser u) || u.getSchoolId() == null)
            throw new BusinessLogicException("Sign in to your school to see the timetable");
        var year = years.findBySchoolIdAndIsActiveTrue(u.getSchoolId())
            .orElseThrow(() -> new BusinessLogicException("Open an academic session first (Academic Session)"));
        return new Ctx(u.getSchoolId(), u.getUserId(), year.getId(), year.getName(), u);
    }

    private static boolean manages(AuthenticatedUser u) {
        return u.hasRole(UserRole.SCHOOL_ADMIN) || u.hasRole(UserRole.PRINCIPAL);
    }

    private String myName(Ctx c) {
        return names(List.of(c.userId())).getOrDefault(c.userId(), c.user().getUsername());
    }

    // ------------------------------------------------------------------ lookups

    private List<Integer> days(Ctx c) {
        List<String> v = jdbc.queryForList("SELECT working_days FROM timetable_settings WHERE school_id = ? AND academic_year_id = ?",
            String.class, c.schoolId(), c.yearId());
        return v.isEmpty() ? TimetableRules.DEFAULT_DAYS : TimetableRules.parseDays(v.get(0));
    }

    private List<Slot> slots(Ctx c) {
        return jdbc.query("SELECT id, position, label, start_time, end_time, kind FROM timetable_slots WHERE school_id = ? AND academic_year_id = ? ORDER BY start_time",
            (rs, i) -> new Slot(rs.getObject("id", UUID.class), rs.getInt("position"), rs.getString("label"),
                rs.getTime("start_time").toLocalTime(), rs.getTime("end_time").toLocalTime(), rs.getString("kind")),
            c.schoolId(), c.yearId());
    }

    private Map<UUID, String> sectionNames(Ctx c) {
        Map<UUID, String> m = new LinkedHashMap<>();
        jdbc.query("""
            SELECT s.id, c.name AS cname, s.name AS sname FROM academic_sections s JOIN academic_classes c ON c.id = s.class_id
            WHERE s.school_id = ? AND COALESCE(s.is_active, true) ORDER BY c.name, s.name""",
            rs -> { m.put(rs.getObject("id", UUID.class), TimetableRules.sectionLabel(rs.getString("cname"), rs.getString("sname"))); }, c.schoolId());
        return m;
    }

    private List<Map<String, Object>> sections(Ctx c) {
        return jdbc.query("""
            SELECT s.id, s.class_id, c.name AS cname, s.name AS sname FROM academic_sections s JOIN academic_classes c ON c.id = s.class_id
            WHERE s.school_id = ? AND COALESCE(s.is_active, true)""",
            (rs, i) -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", rs.getObject("id", UUID.class));
                m.put("classId", rs.getObject("class_id", UUID.class));
                m.put("className", rs.getString("cname"));
                m.put("name", rs.getString("cname") + " " + rs.getString("sname"));
                return m;
            }, c.schoolId()).stream()
            .sorted(Comparator.comparing((Map<String, Object> m) -> classOrder((String) m.get("className"))).thenComparing(m -> (String) m.get("name")))
            .toList();
    }

    /** Playgroup, Nursery, LKG, UKG first, in that order; anything else after, by name. */
    private static int classOrder(String name) {
        int i = List.of("playgroup", "nursery", "lkg", "ukg").indexOf(name == null ? "" : name.toLowerCase(Locale.ROOT));
        return i < 0 ? 10 : i;
    }

    private List<Map<String, Object>> teachers(Ctx c) {
        return jdbc.query("""
            SELECT id, first_name, last_name FROM app_users
            WHERE school_id = ? AND status = 'ACTIVE' AND (role IN ('TEACHER', 'PRINCIPAL') OR additional_roles LIKE '%TEACHER%')
            ORDER BY first_name, last_name""",
            (rs, i) -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", rs.getObject("id", UUID.class));
                m.put("name", full(rs.getString("first_name"), rs.getString("last_name")));
                return m;
            }, c.schoolId());
    }

    private Map<UUID, String> names(Collection<UUID> ids) {
        Map<UUID, String> m = new HashMap<>();
        List<UUID> list = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (list.isEmpty()) return m;
        String in = list.stream().map(x -> "?").collect(Collectors.joining(","));
        jdbc.query("SELECT id, first_name, last_name FROM app_users WHERE id IN (" + in + ")",
            rs -> { m.put(rs.getObject("id", UUID.class), full(rs.getString("first_name"), rs.getString("last_name"))); }, list.toArray());
        return m;
    }

    private static String full(String f, String l) {
        return ((f == null ? "" : f) + " " + (l == null ? "" : l)).trim();
    }

    private Map<UUID, String> subjectNames(Ctx c) {
        Map<UUID, String> m = new HashMap<>();
        jdbc.query("SELECT id, name FROM academic_subjects WHERE school_id = ?", rs -> { m.put(rs.getObject("id", UUID.class), rs.getString("name")); }, c.schoolId());
        return m;
    }

    private record Lesson(UUID id, UUID sectionId, int day, UUID slotId, String activity, UUID subjectId, UUID teacherId, String room, String notes) {}

    private List<Lesson> lessons(Ctx c, String where, Object... args) {
        Object[] all = new Object[args.length + 2];
        all[0] = c.schoolId();
        all[1] = c.yearId();
        System.arraycopy(args, 0, all, 2, args.length);
        return jdbc.query("SELECT id, section_id, day_of_week, slot_id, activity, subject_id, teacher_user_id, room, notes FROM timetable_lessons "
                + "WHERE school_id = ? AND academic_year_id = ?" + (where.isEmpty() ? "" : " AND " + where),
            (rs, i) -> new Lesson(rs.getObject("id", UUID.class), rs.getObject("section_id", UUID.class), rs.getInt("day_of_week"),
                rs.getObject("slot_id", UUID.class), rs.getString("activity"), rs.getObject("subject_id", UUID.class),
                rs.getObject("teacher_user_id", UUID.class), rs.getString("room"), rs.getString("notes")), all);
    }

    // ------------------------------------------------------------------ setup

    public Map<String, Object> setup() {
        Ctx c = ctx();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("academicYear", Map.of("id", c.yearId(), "name", c.yearName()));
        out.put("days", days(c));
        out.put("slots", slots(c).stream().map(TimetableBuilderService::slotView).toList());
        out.put("sections", sections(c));
        out.put("teachers", teachers(c));
        out.put("subjects", jdbc.query("SELECT id, class_id, name FROM academic_subjects WHERE school_id = ? AND COALESCE(is_active, true) ORDER BY name",
            (rs, i) -> Map.of("id", rs.getObject("id", UUID.class), "classId", rs.getObject("class_id", UUID.class) == null ? "" : rs.getObject("class_id", UUID.class).toString(), "name", rs.getString("name")), c.schoolId()));
        out.put("activities", TimetableRules.ACTIVITIES);
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM timetable_lessons WHERE school_id = ? AND academic_year_id = ?", Long.class, c.schoolId(), c.yearId());
        out.put("lessonCount", n == null ? 0 : n);
        out.put("canManage", manages(c.user()));
        out.put("today", today());
        return out;
    }

    private static Map<String, Object> slotView(Slot s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.id());
        m.put("position", s.position());
        m.put("label", s.label());
        m.put("start", s.start().toString());
        m.put("end", s.end().toString());
        m.put("kind", s.kind());
        return m;
    }

    @Transactional
    public Map<String, Object> saveSlots(List<SlotInput> input) {
        Ctx c = ctx();
        List<Slot> checked = TimetableRules.checkSlots(input);
        List<Slot> existing = slots(c);
        Set<UUID> keep = checked.stream().map(Slot::id).filter(Objects::nonNull).collect(Collectors.toSet());
        for (Slot old : existing) {
            if (keep.contains(old.id())) continue;
            Long used = jdbc.queryForObject("SELECT COUNT(*) FROM timetable_lessons WHERE slot_id = ?", Long.class, old.id());
            if (used != null && used > 0)
                throw new BusinessLogicException(used + " lesson" + (used == 1 ? " is" : "s are") + " in " + old.label() + ". Clear them from the grid before removing it.");
        }
        Set<UUID> existingIds = existing.stream().map(Slot::id).collect(Collectors.toSet());
        for (Slot s : checked) {
            if (s.id() != null && existingIds.contains(s.id())) {
                if ("BREAK".equals(s.kind())) {
                    Long used = jdbc.queryForObject("SELECT COUNT(*) FROM timetable_lessons WHERE slot_id = ?", Long.class, s.id());
                    if (used != null && used > 0) throw new BusinessLogicException(s.label() + " has lessons in it, so it can't become a break");
                }
                jdbc.update("UPDATE timetable_slots SET position = ?, label = ?, start_time = ?, end_time = ?, kind = ? WHERE id = ?",
                    s.position(), s.label(), Time.valueOf(s.start()), Time.valueOf(s.end()), s.kind(), s.id());
            } else {
                jdbc.update("INSERT INTO timetable_slots (id, school_id, academic_year_id, position, label, start_time, end_time, kind) VALUES (?,?,?,?,?,?,?,?)",
                    UUID.randomUUID(), c.schoolId(), c.yearId(), s.position(), s.label(), Time.valueOf(s.start()), Time.valueOf(s.end()), s.kind());
            }
        }
        for (Slot old : existing) if (!keep.contains(old.id())) jdbc.update("DELETE FROM timetable_slots WHERE id = ?", old.id());
        return setup();
    }

    @Transactional
    public Map<String, Object> usePlaySchoolDay() {
        Ctx c = ctx();
        if (!slots(c).isEmpty()) throw new BusinessLogicException("The periods are already set; edit them instead");
        return saveSlots(TimetableRules.playSchoolDay());
    }

    @Transactional
    public Map<String, Object> saveDays(List<Integer> raw) {
        Ctx c = ctx();
        List<Integer> d = TimetableRules.days(raw);
        List<Integer> dropped = days(c).stream().filter(x -> !d.contains(x)).toList();
        for (Integer day : dropped) {
            Long used = jdbc.queryForObject("SELECT COUNT(*) FROM timetable_lessons WHERE school_id = ? AND academic_year_id = ? AND day_of_week = ?",
                Long.class, c.schoolId(), c.yearId(), day);
            if (used != null && used > 0) throw new BusinessLogicException(TimetableRules.dayName(day) + " has " + used + " lessons. Clear them before removing the day.");
        }
        String csv = d.stream().map(String::valueOf).collect(Collectors.joining(","));
        int n = jdbc.update("UPDATE timetable_settings SET working_days = ?, updated_at = ? WHERE school_id = ? AND academic_year_id = ?",
            csv, Timestamp.valueOf(LocalDateTime.now(IST)), c.schoolId(), c.yearId());
        if (n == 0) jdbc.update("INSERT INTO timetable_settings (id, school_id, academic_year_id, working_days, updated_at) VALUES (?,?,?,?,?)",
            UUID.randomUUID(), c.schoolId(), c.yearId(), csv, Timestamp.valueOf(LocalDateTime.now(IST)));
        return setup();
    }

    // ------------------------------------------------------------------ grids

    /** One section's week, with cover arranged for the week containing {@code weekOf}. */
    public Map<String, Object> sectionGrid(UUID sectionId, LocalDate weekOf) {
        Ctx c = ctx();
        Map<UUID, String> sec = sectionNames(c);
        if (!sec.containsKey(sectionId)) throw new ResourceNotFoundException("Section not found");
        return grid(c, lessons(c, "section_id = ?", sectionId), weekOf, Map.of("sectionId", sectionId, "title", sec.get(sectionId)));
    }

    public Map<String, Object> teacherGrid(UUID teacherId, LocalDate weekOf) {
        Ctx c = ctx();
        String name = names(List.of(teacherId)).get(teacherId);
        if (name == null) throw new ResourceNotFoundException("Teacher not found");
        Map<String, Object> g = grid(c, lessons(c, "teacher_user_id = ?", teacherId), weekOf, Map.of("teacherId", teacherId, "title", name));
        g.put("covers", covers(c, teacherId, weekOf));
        return g;
    }

    private Map<String, Object> grid(Ctx c, List<Lesson> ls, LocalDate weekOf, Map<String, Object> head) {
        LocalDate monday = (weekOf == null ? today() : weekOf).with(DayOfWeek.MONDAY);
        Map<UUID, String> sec = sectionNames(c);
        Map<UUID, String> subj = subjectNames(c);
        Set<UUID> people = ls.stream().map(Lesson::teacherId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, Map<String, Object>> subs = new HashMap<>();
        if (!ls.isEmpty()) {
            String in = ls.stream().map(x -> "?").collect(Collectors.joining(","));
            List<Object> args = new ArrayList<>(ls.stream().map(Lesson::id).toList());
            args.add(Date.valueOf(monday));
            args.add(Date.valueOf(monday.plusDays(6)));
            jdbc.query("SELECT id, lesson_id, on_date, substitute_user_id, reason FROM timetable_substitutions WHERE lesson_id IN (" + in + ") AND on_date BETWEEN ? AND ?",
                rs -> {
                    UUID sub = rs.getObject("substitute_user_id", UUID.class);
                    people.add(sub);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getObject("id", UUID.class));
                    m.put("date", rs.getDate("on_date").toLocalDate());
                    m.put("substituteId", sub);
                    m.put("reason", rs.getString("reason"));
                    subs.put(rs.getObject("lesson_id", UUID.class), m);
                }, args.toArray());
        }
        Map<UUID, String> who = names(people);
        subs.values().forEach(m -> m.put("substituteName", who.get((UUID) m.get("substituteId"))));
        Map<String, Object> out = new LinkedHashMap<>(head);
        out.put("weekOf", monday);
        out.put("days", days(c));
        out.put("slots", slots(c).stream().map(TimetableBuilderService::slotView).toList());
        out.put("lessons", ls.stream().map(l -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", l.id());
            m.put("sectionId", l.sectionId());
            m.put("sectionName", sec.get(l.sectionId()));
            m.put("day", l.day());
            m.put("slotId", l.slotId());
            m.put("activity", l.activity());
            m.put("subjectId", l.subjectId());
            m.put("subjectName", l.subjectId() == null ? null : subj.get(l.subjectId()));
            m.put("teacherId", l.teacherId());
            m.put("teacherName", l.teacherId() == null ? null : who.get(l.teacherId()));
            m.put("room", l.room());
            m.put("notes", l.notes());
            if (subs.containsKey(l.id())) m.put("substitution", subs.get(l.id()));
            return m;
        }).toList());
        out.put("canManage", manages(c.user()));
        return out;
    }

    /** Lessons this teacher covers for others in the week. */
    private List<Map<String, Object>> covers(Ctx c, UUID teacherId, LocalDate weekOf) {
        LocalDate monday = (weekOf == null ? today() : weekOf).with(DayOfWeek.MONDAY);
        Map<UUID, String> sec = sectionNames(c);
        List<Map<String, Object>> out = new ArrayList<>();
        jdbc.query("""
            SELECT t.id, t.on_date, t.reason, l.section_id, l.slot_id, l.activity, l.teacher_user_id FROM timetable_substitutions t
            JOIN timetable_lessons l ON l.id = t.lesson_id
            WHERE t.substitute_user_id = ? AND t.on_date BETWEEN ? AND ? ORDER BY t.on_date""",
            rs -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", rs.getObject("id", UUID.class));
                m.put("date", rs.getDate("on_date").toLocalDate());
                m.put("sectionName", sec.get(rs.getObject("section_id", UUID.class)));
                m.put("slotId", rs.getObject("slot_id", UUID.class));
                m.put("activity", rs.getString("activity"));
                m.put("forTeacherId", rs.getObject("teacher_user_id", UUID.class));
                m.put("reason", rs.getString("reason"));
                out.add(m);
            }, teacherId, Date.valueOf(monday), Date.valueOf(monday.plusDays(6)));
        Map<UUID, String> who = names(out.stream().map(m -> (UUID) m.get("forTeacherId")).toList());
        out.forEach(m -> m.put("forTeacherName", who.get((UUID) m.get("forTeacherId"))));
        return out;
    }

    /** Teachers see their own week; parents see each child's class week. */
    public Map<String, Object> mine(LocalDate weekOf) {
        Ctx c = ctx();
        Map<String, Object> out = new LinkedHashMap<>();
        boolean teaches = c.user().hasRole(UserRole.TEACHER) || c.user().hasRole(UserRole.PRINCIPAL);
        if (teaches) out.put("teacher", teacherGrid(c.userId(), weekOf));
        List<Map<String, Object>> kids = new ArrayList<>();
        if (c.user().hasRole(UserRole.PARENT) && accessAdmin != null) {
            for (var ch : accessAdmin.getMyAccess().children()) {
                List<UUID> sec = jdbc.queryForList("SELECT section_id FROM students WHERE id = ? AND section_id IS NOT NULL", UUID.class, ch.studentId());
                Map<String, Object> k = new LinkedHashMap<>();
                k.put("studentId", ch.studentId());
                k.put("studentName", ch.studentName());
                if (!sec.isEmpty() && sectionNames(c).containsKey(sec.get(0))) k.put("grid", sectionGrid(sec.get(0), weekOf));
                kids.add(k);
            }
        }
        out.put("children", kids);
        return out;
    }

    // ------------------------------------------------------------------ editing

    public record CellInput(int day, UUID slotId, String activity, UUID subjectId, UUID teacherId, String room, String notes) {}

    @Transactional
    public Map<String, Object> saveCell(UUID sectionId, CellInput in) {
        Ctx c = ctx();
        Map<UUID, String> sec = sectionNames(c);
        if (!sec.containsKey(sectionId)) throw new ResourceNotFoundException("Section not found");
        if (!days(c).contains(in.day())) throw new BusinessLogicException("The school doesn't run on " + TimetableRules.dayName(Math.max(1, Math.min(7, in.day()))) + "s");
        Slot slot = slots(c).stream().filter(s -> s.id().equals(in.slotId())).findFirst()
            .orElseThrow(() -> new BusinessLogicException("Choose a period from the bell schedule"));
        if ("BREAK".equals(slot.kind())) throw new BusinessLogicException(slot.label() + " is a break");
        String activity = TimetableRules.activity(in.activity());
        String room = TimetableRules.room(in.room());
        if (in.teacherId() != null && teachers(c).stream().noneMatch(t -> in.teacherId().equals(t.get("id"))))
            throw new BusinessLogicException("Choose a teacher from this school");
        if (in.subjectId() != null && !subjectNames(c).containsKey(in.subjectId())) throw new BusinessLogicException("Choose a subject from this school");
        String clash = TimetableRules.clash(sectionId, in.teacherId(), room, bookings(c, in.day(), in.slotId()));
        if (clash != null) throw new BusinessLogicException(clash);
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(IST));
        String by = myName(c);
        int n = jdbc.update("""
            UPDATE timetable_lessons SET activity = ?, subject_id = ?, teacher_user_id = ?, room = ?, notes = ?, updated_by = ?, updated_at = ?
            WHERE section_id = ? AND day_of_week = ? AND slot_id = ?""",
            activity, in.subjectId(), in.teacherId(), room, TimetableRules.text(in.notes(), 200), by, now, sectionId, in.day(), in.slotId());
        if (n == 0) jdbc.update("""
            INSERT INTO timetable_lessons (id, school_id, academic_year_id, section_id, day_of_week, slot_id, activity, subject_id, teacher_user_id, room, notes, updated_by, updated_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            UUID.randomUUID(), c.schoolId(), c.yearId(), sectionId, in.day(), in.slotId(), activity, in.subjectId(), in.teacherId(), room,
            TimetableRules.text(in.notes(), 200), by, now);
        Map<String, Object> g = sectionGrid(sectionId, null);
        List<String> warnings = new ArrayList<>();
        if (in.teacherId() != null) {
            Long assigned = jdbc.queryForObject("""
                SELECT COUNT(*) FROM teacher_class_assignments a JOIN academic_sections s ON s.class_id = a.class_id
                WHERE a.teacher_user_id = ? AND s.id = ?""", Long.class, in.teacherId(), sectionId);
            if (assigned == null || assigned == 0) warnings.add(names(List.of(in.teacherId())).get(in.teacherId()) + " isn't assigned to this class in Class Management.");
        }
        g.put("warnings", warnings);
        return g;
    }

    private List<Booking> bookings(Ctx c, int day, UUID slotId) {
        Map<UUID, String> sec = sectionNames(c);
        List<Lesson> same = lessons(c, "day_of_week = ? AND slot_id = ?", day, slotId);
        Map<UUID, String> who = names(same.stream().map(Lesson::teacherId).toList());
        return same.stream().map(l -> new Booking(l.sectionId(), sec.getOrDefault(l.sectionId(), "another class"), l.teacherId(),
            l.teacherId() == null ? null : who.get(l.teacherId()), l.room())).toList();
    }

    @Transactional
    public void deleteLesson(UUID id) {
        Ctx c = ctx();
        int n = jdbc.update("DELETE FROM timetable_lessons WHERE id = ? AND school_id = ?", id, c.schoolId());
        if (n == 0) throw new ResourceNotFoundException("Lesson not found");
    }

    @Transactional
    public Map<String, Object> clearSection(UUID sectionId) {
        Ctx c = ctx();
        if (!sectionNames(c).containsKey(sectionId)) throw new ResourceNotFoundException("Section not found");
        int n = jdbc.update("DELETE FROM timetable_lessons WHERE school_id = ? AND academic_year_id = ? AND section_id = ?", c.schoolId(), c.yearId(), sectionId);
        return Map.of("cleared", n);
    }

    /** Copies one section's week to others. Teachers who would clash are left off, and the copy says where. */
    @Transactional
    public Map<String, Object> copy(UUID fromSection, List<UUID> targets, boolean replace) {
        Ctx c = ctx();
        Map<UUID, String> sec = sectionNames(c);
        if (!sec.containsKey(fromSection)) throw new ResourceNotFoundException("Section not found");
        if (targets == null || targets.isEmpty()) throw new BusinessLogicException("Choose the sections to copy to");
        List<Lesson> source = lessons(c, "section_id = ?", fromSection);
        if (source.isEmpty()) throw new BusinessLogicException(sec.get(fromSection) + " has nothing to copy yet");
        int copied = 0;
        List<String> notes = new ArrayList<>();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(IST));
        String by = myName(c);
        Map<UUID, String> who = names(source.stream().map(Lesson::teacherId).toList());
        for (UUID t : targets) {
            if (t.equals(fromSection) || !sec.containsKey(t)) continue;
            if (replace) jdbc.update("DELETE FROM timetable_lessons WHERE school_id = ? AND academic_year_id = ? AND section_id = ?", c.schoolId(), c.yearId(), t);
            Set<String> filled = lessons(c, "section_id = ?", t).stream().map(l -> l.day() + ":" + l.slotId()).collect(Collectors.toSet());
            for (Lesson l : source) {
                if (filled.contains(l.day() + ":" + l.slotId())) continue;
                UUID teacher = l.teacherId();
                String room = l.room();
                if (TimetableRules.clash(t, teacher, null, bookings(c, l.day(), l.slotId())) != null) {
                    notes.add(sec.get(t) + ", " + TimetableRules.dayName(l.day()) + ": " + who.get(teacher) + " is busy, so no teacher was set");
                    teacher = null;
                }
                if (room != null && TimetableRules.clash(t, null, room, bookings(c, l.day(), l.slotId())) != null) room = null;
                jdbc.update("""
                    INSERT INTO timetable_lessons (id, school_id, academic_year_id, section_id, day_of_week, slot_id, activity, subject_id, teacher_user_id, room, notes, updated_by, updated_at)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                    UUID.randomUUID(), c.schoolId(), c.yearId(), t, l.day(), l.slotId(), l.activity(), l.subjectId(), teacher, room, l.notes(), by, now);
                copied++;
            }
        }
        return Map.of("copied", copied, "notes", notes.size() > 20 ? notes.subList(0, 20) : notes, "skippedTeachers", notes.size());
    }

    // ------------------------------------------------------------------ substitutions

    /** For a date: who is on approved leave, their lessons that day, and cover already arranged. */
    public Map<String, Object> substitutionDay(LocalDate date) {
        Ctx c = ctx();
        LocalDate d = date == null ? today() : date;
        int dow = d.getDayOfWeek().getValue();
        Set<UUID> onLeave = new HashSet<>(jdbc.queryForList("""
            SELECT DISTINCT COALESCE(sd.user_id, u.id) FROM staff_leave_applications l
            JOIN staff_members m ON m.id = l.staff_id
            LEFT JOIN staff_details sd ON sd.staff_id = m.id
            LEFT JOIN app_users u ON LOWER(u.email) = LOWER(m.email)
            WHERE l.status = 'APPROVED' AND ? BETWEEN l.start_date AND l.end_date""", UUID.class, Date.valueOf(d)));
        onLeave.remove(null);
        Map<UUID, String> sec = sectionNames(c);
        Map<UUID, Slot> slotById = slots(c).stream().collect(Collectors.toMap(Slot::id, s -> s));
        List<Lesson> dayLessons = days(c).contains(dow) ? lessons(c, "day_of_week = ?", dow) : List.of();
        Map<UUID, Map<String, Object>> subs = new HashMap<>();
        jdbc.query("SELECT id, lesson_id, substitute_user_id, reason, created_by FROM timetable_substitutions WHERE school_id = ? AND on_date = ?", rs -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getObject("id", UUID.class));
            m.put("substituteId", rs.getObject("substitute_user_id", UUID.class));
            m.put("reason", rs.getString("reason"));
            m.put("createdBy", rs.getString("created_by"));
            subs.put(rs.getObject("lesson_id", UUID.class), m);
        }, c.schoolId(), Date.valueOf(d));
        Set<UUID> people = new HashSet<>(onLeave);
        dayLessons.forEach(l -> people.add(l.teacherId()));
        subs.values().forEach(m -> people.add((UUID) m.get("substituteId")));
        Map<UUID, String> who = names(people);
        subs.values().forEach(m -> m.put("substituteName", who.get((UUID) m.get("substituteId"))));
        List<Map<String, Object>> rows = dayLessons.stream().filter(l -> l.teacherId() != null)
            .sorted(Comparator.comparing((Lesson l) -> slotById.containsKey(l.slotId()) ? slotById.get(l.slotId()).start() : LocalTime.MAX)
                .thenComparing(l -> sec.getOrDefault(l.sectionId(), "")))
            .map(l -> {
                Slot s = slotById.get(l.slotId());
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("lessonId", l.id());
                m.put("sectionName", sec.get(l.sectionId()));
                m.put("slotId", l.slotId());
                m.put("slotLabel", s == null ? "" : s.label());
                m.put("time", s == null ? "" : s.start() + "–" + s.end());
                m.put("activity", l.activity());
                m.put("teacherId", l.teacherId());
                m.put("teacherName", who.get(l.teacherId()));
                m.put("teacherOnLeave", onLeave.contains(l.teacherId()));
                if (subs.containsKey(l.id())) m.put("substitution", subs.get(l.id()));
                return m;
            }).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("date", d);
        out.put("schoolDay", days(c).contains(dow));
        out.put("onLeave", onLeave.stream().map(id -> Map.of("id", id, "name", who.getOrDefault(id, "Staff member"))).toList());
        out.put("lessons", rows);
        out.put("needsCover", rows.stream().filter(r -> Boolean.TRUE.equals(r.get("teacherOnLeave")) && !r.containsKey("substitution")).count());
        out.put("canManage", manages(c.user()));
        return out;
    }

    /** Teachers with nothing in that period on that date, not on leave. */
    public List<Map<String, Object>> freeTeachers(LocalDate date, UUID slotId) {
        Ctx c = ctx();
        int dow = date.getDayOfWeek().getValue();
        Set<UUID> busy = lessons(c, "day_of_week = ? AND slot_id = ?", dow, slotId).stream().map(Lesson::teacherId).filter(Objects::nonNull).collect(Collectors.toSet());
        busy.addAll(jdbc.queryForList("""
            SELECT t.substitute_user_id FROM timetable_substitutions t JOIN timetable_lessons l ON l.id = t.lesson_id
            WHERE t.on_date = ? AND l.slot_id = ?""", UUID.class, Date.valueOf(date), slotId));
        Set<UUID> leave = new HashSet<>(jdbc.queryForList("""
            SELECT DISTINCT COALESCE(sd.user_id, u.id) FROM staff_leave_applications l
            JOIN staff_members m ON m.id = l.staff_id LEFT JOIN staff_details sd ON sd.staff_id = m.id
            LEFT JOIN app_users u ON LOWER(u.email) = LOWER(m.email)
            WHERE l.status = 'APPROVED' AND ? BETWEEN l.start_date AND l.end_date""", UUID.class, Date.valueOf(date)));
        return teachers(c).stream().filter(t -> !busy.contains(t.get("id")) && !leave.contains(t.get("id"))).toList();
    }

    @Transactional
    public Map<String, Object> addSubstitution(UUID lessonId, LocalDate date, UUID substituteId, String reason) {
        Ctx c = ctx();
        Lesson l = lessons(c, "id = ?", lessonId).stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Lesson not found"));
        TimetableRules.checkSubstitutionDate(date, l.day(), days(c), today());
        if (substituteId == null) throw new BusinessLogicException("Choose who will take the class");
        if (substituteId.equals(l.teacherId())) throw new BusinessLogicException("That is the class's own teacher");
        if (freeTeachers(date, l.slotId()).stream().noneMatch(t -> substituteId.equals(t.get("id"))))
            throw new BusinessLogicException(names(List.of(substituteId)).getOrDefault(substituteId, "That teacher") + " isn't free then");
        Long exists = jdbc.queryForObject("SELECT COUNT(*) FROM timetable_substitutions WHERE lesson_id = ? AND on_date = ?", Long.class, lessonId, Date.valueOf(date));
        if (exists != null && exists > 0) throw new BusinessLogicException("Cover is already arranged for this lesson; remove it first");
        jdbc.update("INSERT INTO timetable_substitutions (id, school_id, lesson_id, on_date, substitute_user_id, reason, created_by, created_at) VALUES (?,?,?,?,?,?,?,?)",
            UUID.randomUUID(), c.schoolId(), lessonId, Date.valueOf(date), substituteId, TimetableRules.text(reason, 200), myName(c), Timestamp.valueOf(LocalDateTime.now(IST)));
        Slot s = slots(c).stream().filter(x -> x.id().equals(l.slotId())).findFirst().orElse(null);
        if (notifications != null) {
            try {
                notifications.notify(new NotificationMessage(c.schoolId(), substituteId, "Cover class " + date,
                    "Please take " + sectionNames(c).get(l.sectionId()) + " — " + l.activity() + (s == null ? "" : " (" + s.label() + ", " + s.start() + "–" + s.end() + ")")
                        + " on " + TimetableRules.dayName(l.day()) + " " + date + ".", CATEGORY, "/timetable"));
            } catch (RuntimeException ignored) { }
        }
        return substitutionDay(date);
    }

    @Transactional
    public Map<String, Object> removeSubstitution(UUID id) {
        Ctx c = ctx();
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT t.on_date, t.substitute_user_id, l.section_id, l.activity FROM timetable_substitutions t
            JOIN timetable_lessons l ON l.id = t.lesson_id WHERE t.id = ? AND t.school_id = ?""", id, c.schoolId());
        if (rows.isEmpty()) throw new ResourceNotFoundException("Cover not found");
        Map<String, Object> r = rows.get(0);
        LocalDate date = ((java.sql.Date) r.get("on_date")).toLocalDate();
        jdbc.update("DELETE FROM timetable_substitutions WHERE id = ?", id);
        if (notifications != null && r.get("substitute_user_id") != null) {
            try {
                notifications.notify(new NotificationMessage(c.schoolId(), (UUID) r.get("substitute_user_id"), "Cover cancelled " + date,
                    "You no longer need to take " + sectionNames(c).get((UUID) r.get("section_id")) + " — " + r.get("activity") + " on " + date + ".", CATEGORY, "/timetable"));
            } catch (RuntimeException ignored) { }
        }
        return substitutionDay(date);
    }
}

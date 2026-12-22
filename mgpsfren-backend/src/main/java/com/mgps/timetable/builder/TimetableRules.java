package com.mgps.timetable.builder;

import com.mgps.common.exception.BusinessLogicException;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

/** The timetable builder's rules (#59), kept free of the database so they can be tested directly. */
public final class TimetableRules {
    private TimetableRules() {}

    public static final List<Integer> DEFAULT_DAYS = List.of(1, 2, 3, 4, 5, 6);
    public static final int MAX_SLOTS = 14;
    public static final LocalTime EARLIEST = LocalTime.of(6, 0);
    public static final LocalTime LATEST = LocalTime.of(20, 0);

    /** Common play-school activities offered as suggestions; anything else can be typed. */
    public static final List<String> ACTIVITIES = List.of("Circle time", "Phonics", "Numbers", "English", "Hindi", "EVS", "Rhymes & music",
        "Art & craft", "Story time", "Free play", "Outdoor play", "Yoga & movement", "Sensory play", "Show & tell", "Dance", "Snack", "Nap");

    public record Slot(UUID id, int position, String label, LocalTime start, LocalTime end, String kind) {}

    /** A slot as typed, before it is saved. */
    public record SlotInput(UUID id, String label, LocalTime start, LocalTime end, String kind) {}

    /** Checks a whole bell schedule: labels, times inside the school day, no overlaps. Returns it ordered by start. */
    public static List<Slot> checkSlots(List<SlotInput> in) {
        if (in == null || in.isEmpty()) throw new BusinessLogicException("Add at least one period");
        if (in.size() > MAX_SLOTS) throw new BusinessLogicException("A day can have up to " + MAX_SLOTS + " periods and breaks");
        List<SlotInput> sorted = new ArrayList<>(in);
        for (SlotInput s : sorted) {
            if (s.start() == null || s.end() == null) throw new BusinessLogicException("Every period needs a start and end time");
        }
        sorted.sort(Comparator.comparing(SlotInput::start));
        List<Slot> out = new ArrayList<>();
        Set<String> labels = new HashSet<>();
        SlotInput prev = null;
        int pos = 1;
        for (SlotInput s : sorted) {
            String label = s.label() == null ? "" : s.label().trim().replaceAll("\\s+", " ");
            if (label.isEmpty() || label.length() > 30) throw new BusinessLogicException("Give each period a short name (up to 30 characters)");
            if (!labels.add(label.toLowerCase(Locale.ROOT))) throw new BusinessLogicException("Two periods are both called " + label);
            if (!s.end().isAfter(s.start())) throw new BusinessLogicException(label + " must end after it starts");
            if (s.start().isBefore(EARLIEST) || s.end().isAfter(LATEST)) throw new BusinessLogicException(label + " should be between 6:00 am and 8:00 pm");
            if (prev != null && s.start().isBefore(prev.end())) throw new BusinessLogicException(label + " overlaps " + prev.label().trim());
            String kind = "BREAK".equalsIgnoreCase(s.kind()) ? "BREAK" : "PERIOD";
            out.add(new Slot(s.id(), pos++, label, s.start(), s.end(), kind));
            prev = s;
        }
        return out;
    }

    /** A play-school morning to start from: 9:00 to 12:30. */
    public static List<SlotInput> playSchoolDay() {
        return List.of(
            new SlotInput(null, "Period 1", LocalTime.of(9, 0), LocalTime.of(9, 30), "PERIOD"),
            new SlotInput(null, "Period 2", LocalTime.of(9, 30), LocalTime.of(10, 0), "PERIOD"),
            new SlotInput(null, "Snack break", LocalTime.of(10, 0), LocalTime.of(10, 20), "BREAK"),
            new SlotInput(null, "Period 3", LocalTime.of(10, 20), LocalTime.of(10, 50), "PERIOD"),
            new SlotInput(null, "Period 4", LocalTime.of(10, 50), LocalTime.of(11, 20), "PERIOD"),
            new SlotInput(null, "Play break", LocalTime.of(11, 20), LocalTime.of(11, 40), "BREAK"),
            new SlotInput(null, "Period 5", LocalTime.of(11, 40), LocalTime.of(12, 10), "PERIOD"),
            new SlotInput(null, "Period 6", LocalTime.of(12, 10), LocalTime.of(12, 30), "PERIOD"));
    }

    public static List<Integer> days(Collection<Integer> raw) {
        if (raw == null || raw.isEmpty()) throw new BusinessLogicException("Choose the days the school runs");
        TreeSet<Integer> d = new TreeSet<>();
        for (Integer i : raw) {
            if (i == null || i < 1 || i > 7) throw new BusinessLogicException("Days run from Monday (1) to Sunday (7)");
            d.add(i);
        }
        return List.copyOf(d);
    }

    public static List<Integer> parseDays(String csv) {
        if (csv == null || csv.isBlank()) return DEFAULT_DAYS;
        List<Integer> out = new ArrayList<>();
        for (String p : csv.split(",")) {
            try { out.add(Integer.parseInt(p.trim())); } catch (NumberFormatException ignored) { }
        }
        return out.isEmpty() ? DEFAULT_DAYS : days(out);
    }

    public static String activity(String raw) {
        String a = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (a.isEmpty()) throw new BusinessLogicException("Say what happens in this period, e.g. Phonics");
        if (a.length() > 80) throw new BusinessLogicException("Keep the activity under 80 characters");
        return a;
    }

    public static String room(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String r = raw.trim().replaceAll("\\s+", " ");
        if (r.length() > 40) throw new BusinessLogicException("Keep the room name under 40 characters");
        return r;
    }

    /** What is already in one day+period across the school, to check a new lesson against. */
    public record Booking(UUID sectionId, String sectionName, UUID teacherId, String teacherName, String room) {}

    /** Why a lesson can't go here, or null. A teacher or a room can't be in two sections at once. */
    public static String clash(UUID sectionId, UUID teacherId, String room, List<Booking> sameTime) {
        for (Booking b : sameTime) {
            if (b.sectionId().equals(sectionId)) continue;
            if (teacherId != null && teacherId.equals(b.teacherId()))
                return (b.teacherName() == null ? "That teacher" : b.teacherName()) + " already teaches " + b.sectionName() + " at this time";
            if (room != null && b.room() != null && room.equalsIgnoreCase(b.room()))
                return b.room() + " is already used by " + b.sectionName() + " at this time";
        }
        return null;
    }

    /** A substitution must be for a working day matching the lesson's weekday, not too far back or ahead. */
    public static void checkSubstitutionDate(LocalDate date, int lessonDay, List<Integer> workingDays, LocalDate today) {
        if (date == null) throw new BusinessLogicException("Choose the date");
        if (date.isBefore(today.minusDays(7))) throw new BusinessLogicException("That date is more than a week ago");
        if (date.isAfter(today.plusDays(60))) throw new BusinessLogicException("Arrange cover up to two months ahead");
        if (!workingDays.contains(date.getDayOfWeek().getValue())) throw new BusinessLogicException("The school is closed on " + dayName(date.getDayOfWeek().getValue()) + "s");
        if (date.getDayOfWeek().getValue() != lessonDay) throw new BusinessLogicException("That lesson is on " + dayName(lessonDay) + ", not " + dayName(date.getDayOfWeek().getValue()));
    }

    public static String dayName(int d) {
        String n = DayOfWeek.of(d).name();
        return n.charAt(0) + n.substring(1).toLowerCase(Locale.ROOT);
    }

    public static String text(String raw, int max) {
        if (raw == null || raw.isBlank()) return null;
        String t = raw.trim().replaceAll("\\s+", " ");
        return t.length() > max ? t.substring(0, max) : t;
    }

    /** "LKG" + "A" reads "LKG A"; a section already named "LKG A" is not doubled. */
    public static String sectionLabel(String className, String sectionName) {
        String c = className == null ? "" : className.trim(), n = sectionName == null ? "" : sectionName.trim();
        if (c.isEmpty()) return n;
        if (n.isEmpty()) return c;
        return n.toLowerCase(java.util.Locale.ROOT).startsWith(c.toLowerCase(java.util.Locale.ROOT)) ? n : c + " " + n;
    }
}

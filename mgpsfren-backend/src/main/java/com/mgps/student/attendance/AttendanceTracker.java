package com.mgps.student.attendance;

import com.mgps.access.AccessScopeService;
import com.mgps.alerts.ParentAlertService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.student.entity.StudentAttendance;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * What happens around saving a mark: the teachers' edit window, who marked it, the change log,
 * and the parent notice. StudentService calls it when present (it is optional there for unit tests).
 */
@Component
public class AttendanceTracker {

    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    static final Set<UserRole> LEADS = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL, UserRole.SUPER_ADMIN);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    private final AttendanceChangeRepository changes;
    private final AccessScopeService scope;
    private final AppUserRepository users;

    @Autowired(required = false)
    private ParentAlertService alerts;

    public AttendanceTracker(AttendanceChangeRepository changes, AccessScopeService scope, AppUserRepository users) {
        this.changes = changes;
        this.scope = scope;
        this.users = users;
    }

    public LocalDate today() {
        return LocalDate.now(ZONE);
    }

    /** Teachers mark through the register; outside the window only a lead can correct, with a reason. */
    public void assertRegisterOpen(LocalDate day) {
        LocalDate today = today();
        if (day.isAfter(today)) throw new BusinessLogicException("Attendance cannot be marked for a future date");
        if (!AttendanceRules.withinWindow(day, today)) {
            throw new BusinessLogicException("The register for " + day.format(DAY) + " was locked on "
                + AttendanceRules.editableUntil(day).plusDays(1).format(DAY) + ". Teachers can change a register for "
                + AttendanceRules.EDIT_DAYS_AFTER + " days. Ask the principal to correct it.");
        }
    }

    public boolean isLead() {
        AccessScopeService.Scope s = scope.currentScope();
        return s.roles() != null && s.roles().stream().anyMatch(LEADS::contains);
    }

    public UUID me() {
        return scope.currentUserId();
    }

    public String myName() {
        UUID id = me();
        return id == null ? null : users.findById(id).map(AppUser::getDisplayName).orElse(null);
    }

    /**
     * Applies a cleaned mark to a record, stamping who marked it. When the record was already saved and the
     * status or reason changes, the change goes in the log. Returns true when the status or reason changed.
     */
    public boolean apply(UUID schoolId, StudentAttendance record, boolean isNew, AttendanceRules.Mark mark,
                         String note, boolean afterWindow, UUID by, String byName) {
        String oldStatus = isNew || record.getStatus() == null ? null : record.getStatus().name();
        String oldReason = isNew ? null : record.getAbsenceReason();
        boolean changed = isNew || !Objects.equals(oldStatus, mark.status().name()) || !Objects.equals(oldReason, mark.reason());
        boolean touched = changed || !Objects.equals(record.getArrivedAt(), mark.arrivedAt()) || !Objects.equals(record.getRemarks(), mark.remarks());
        if (!isNew && changed) {
            changes.save(new AttendanceChange(schoolId, record.getStudentId(), record.getAttendanceDate(), oldStatus,
                mark.status().name(), oldReason, mark.reason(), note, afterWindow, by, byName));
        }
        record.setStatus(mark.status());
        record.setAbsenceReason(mark.reason());
        record.setArrivedAt(mark.arrivedAt());
        record.setRemarks(mark.remarks());
        if (touched) {
            record.setMarkedBy(by);
            record.setMarkedByName(byName);
        }
        return changed;
    }

    /** After a save: absence/late notices go out now if the daily run has already happened. */
    public int afterSave(UUID schoolId, LocalDate day, Collection<UUID> studentIds) {
        return alerts == null ? 0 : alerts.notifyNow(schoolId, day, studentIds, LocalDateTime.now(ZONE));
    }
}

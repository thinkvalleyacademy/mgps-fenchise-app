package com.mgps.enquiry.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.enquiry.EnquiryRules;
import com.mgps.enquiry.dto.EnquiryRequestDTO;
import com.mgps.enquiry.entity.Enquiry;
import com.mgps.enquiry.entity.EnquiryEvent;
import com.mgps.enquiry.repository.EnquiryEventRepository;
import com.mgps.enquiry.repository.EnquiryRepository;
import com.mgps.headoffice.HeadOfficeAccess;
import com.mgps.school.entity.School;
import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The admissions pipeline (#56, #42). Enquiries live in the master database so head office sees every
 * branch and website enquiries can be routed; branch staff work only their own branch's enquiries.
 */
@Service
public class EnquiryService {

    private static final Logger log = LoggerFactory.getLogger(EnquiryService.class);
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    public static final String CATEGORY = "ENQUIRY";
    public static final String LINK = "/enquiries";
    private static final Set<UserRole> BRANCH_WORKERS = Set.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL);
    private static final Set<UserRole> OWNER_ROLES = Set.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL, UserRole.STAFF);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final EnquiryRepository enquiries;
    private final EnquiryEventRepository events;
    private final TenantExecutionService tenants;
    private final SchoolRepository schools;
    private final AppUserRepository users;

    @Autowired(required = false) private NotificationService notifications;
    @Autowired(required = false) private HeadOfficeAccess headOffice;
    @Autowired(required = false) private com.mgps.audit.ActivityLogService auditLog;

    public EnquiryService(EnquiryRepository enquiries, EnquiryEventRepository events, TenantExecutionService tenants,
                          SchoolRepository schools, AppUserRepository users) {
        this.enquiries = enquiries;
        this.events = events;
        this.tenants = tenants;
        this.schools = schools;
        this.users = users;
    }

    // ------------------------------------------------------------------ views

    public record EnquiryView(UUID id, String fullName, String email, String mobileNumber, String studentClass, String query,
                              String status, String stageLabel, String notes, LocalDateTime createdAt, LocalDateTime updatedAt,
                              UUID schoolId, String branchName, String source, String childName, LocalDate childDob,
                              UUID ownerUserId, String ownerName, LocalDate nextFollowUp, String lostReason,
                              LocalDateTime firstContactAt, UUID duplicateOf, UUID convertedStudentId, LocalDateTime convertedAt,
                              long ageDays, boolean firstResponseOverdue, boolean followUpDue, Double responseHours) {}
    public record EventView(LocalDateTime at, String byName, String type, String text) {}
    public record Detail(EnquiryView enquiry, List<EventView> history, List<EnquiryView> repeats, boolean canEdit, boolean canAssignBranch) {}
    public record Branch(UUID id, String name, String city) {}
    public record Owner(UUID userId, String name, String role) {}
    public record Access(boolean headOffice, boolean canEdit, boolean canAssignBranch, UUID schoolId, List<Branch> branches) {}

    public record NewEnquiry(String fullName, String mobileNumber, String email, String studentClass, String childName, LocalDate childDob,
                             String source, String query, UUID schoolId, UUID ownerUserId, LocalDate nextFollowUp) {}
    /** Every field optional: only those present change. Empty strings clear owner and follow-up date. */
    public record Update(String status, String notes, String note, String ownerUserId, String nextFollowUp, String lostReason,
                         UUID schoolId, String studentClass, String childName, String childDob, String source) {}

    public record BranchRow(UUID schoolId, String branchName, long total, Map<String, Long> byStage, long admitted, Double conversionPct,
                            long open, long firstResponseOverdue, long followUpsDue, Double medianResponseHours) {}
    public record SourceRow(String source, long total, long admitted, Double conversionPct) {}
    public record Report(LocalDate from, LocalDate to, List<BranchRow> branches, BranchRow total, List<SourceRow> sources) {}

    // ------------------------------------------------------------------ who is asking

    record Viewer(UUID userId, String name, boolean headOffice, boolean canEdit, boolean canAssignBranch, UUID schoolId,
                  Optional<Set<UUID>> branches) {
        boolean canSee(Enquiry e) {
            if (!headOffice) return schoolId != null && schoolId.equals(e.getSchoolId());
            if (e.getSchoolId() == null) return branches.isEmpty();
            return branches.map(b -> b.contains(e.getSchoolId())).orElse(true);
        }

        boolean canEdit(Enquiry e) {
            return canEdit && canSee(e);
        }
    }

    Viewer viewer() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser u)) throw new AccessDeniedException("Sign in to see enquiries");
        String name = tenants.inMaster(() -> users.findById(u.getUserId()).map(EnquiryService::fullName).orElse(null));
        if (u.hasRole(UserRole.SUPER_ADMIN)) return new Viewer(u.getUserId(), name, true, true, true, null, Optional.empty());
        if (u.hasRole(UserRole.HO_READONLY) || u.hasRole(UserRole.HO_REGIONAL)) {
            Optional<Set<UUID>> scope = headOffice == null ? Optional.empty() : headOffice.visibleSchools();
            return new Viewer(u.getUserId(), name, true, false, false, null, scope);
        }
        if (u.getSchoolId() != null && BRANCH_WORKERS.stream().anyMatch(u::hasRole)) {
            return new Viewer(u.getUserId(), name, false, true, false, u.getSchoolId(), Optional.of(Set.of(u.getSchoolId())));
        }
        throw new AccessDeniedException("Enquiries are for the school office and head office");
    }

    public Access access() {
        Viewer v = viewer();
        List<Branch> branches = tenants.inMaster(() -> activeBranches().stream()
            .filter(b -> v.branches().map(s -> s.contains(b.id())).orElse(true)).toList());
        return new Access(v.headOffice(), v.canEdit(), v.canAssignBranch(), v.schoolId(), branches);
    }

    // ------------------------------------------------------------------ public website

    /** Branches a family can choose on the website. */
    public List<Branch> publicBranches() {
        return tenants.inMaster(this::activeBranches);
    }

    private List<Branch> activeBranches() {
        return schools.findAll().stream().filter(s -> s.getStatus() == SchoolStatus.ACTIVE)
            .sorted(Comparator.comparing(School::getName, String.CASE_INSENSITIVE_ORDER))
            .map(s -> new Branch(s.getId(), s.getName(), s.getCity())).toList();
    }

    /** An enquiry from the website. Always stored in master, whatever host it came from. */
    public EnquiryView createEnquiry(EnquiryRequestDTO request) {
        String digits = EnquiryRules.mobileDigits(request.getMobileNumber());
        if (digits == null) throw new BusinessLogicException("Enter a 10-digit mobile number");
        return tenants.inMaster(() -> {
            Enquiry e = new Enquiry();
            e.setFullName(clean(request.getFullName(), 255));
            e.setEmail(blankToNull(request.getEmail()));
            e.setMobileNumber(digits);
            e.setSource("WEBSITE");
            e.setChildName(clean(request.getChildName(), 150));
            applyClass(e, request.getStudentClass(), request.getQuery());
            e.setSchoolId(routeTo(request.getBranchId()));
            e.setStatus("NEW");
            e.setCreatedAt(now());
            e.setUpdatedAt(now());
            Enquiry saved = enquiries.save(e);
            event(saved, null, "Website", EnquiryEvent.CREATED, "Enquiry from the website" + (saved.getSchoolId() == null ? ", waiting for head office to choose the branch" : ""));
            flagRepeat(saved, null, "Website");
            if (saved.getSchoolId() != null) tellBranch(saved.getSchoolId(), "New admission enquiry",
                saved.getFullName() + " asked about " + Optional.ofNullable(saved.getStudentClass()).orElse("admission") + " on the website. Please call back within a day.");
            return view(saved, branchNames());
        });
    }

    /** The branch the family chose, or the only branch there is; otherwise head office decides. */
    private UUID routeTo(UUID branchId) {
        List<Branch> active = activeBranches();
        if (branchId != null && active.stream().anyMatch(b -> b.id().equals(branchId))) return branchId;
        return active.size() == 1 ? active.get(0).id() : null;
    }

    // ------------------------------------------------------------------ office

    public List<EnquiryView> list() {
        Viewer v = viewer();
        return tenants.inMaster(() -> {
            Map<UUID, String> names = branchNames();
            return enquiries.findAllByOrderByCreatedAtDesc().stream().filter(v::canSee).map(e -> view(e, names)).toList();
        });
    }

    public Detail detail(UUID id) {
        Viewer v = viewer();
        return tenants.inMaster(() -> {
            Enquiry e = visible(id, v);
            Map<UUID, String> names = branchNames();
            List<EnquiryView> repeats = repeatsOf(e).stream().filter(v::canSee).map(x -> view(x, names)).toList();
            List<EventView> history = events.findByEnquiryIdOrderByAtDesc(id).stream()
                .map(x -> new EventView(x.getAt(), x.getByName(), x.getType(), x.getText())).toList();
            return new Detail(view(e, names), history, repeats, v.canEdit(e), v.canAssignBranch());
        });
    }

    /** Earlier or later enquiries from the same number, for the office to see before calling. */
    public List<EnquiryView> sameNumber(String mobile) {
        Viewer v = viewer();
        String digits = EnquiryRules.mobileDigits(mobile);
        if (digits == null) return List.of();
        return tenants.inMaster(() -> {
            Map<UUID, String> names = branchNames();
            return enquiries.sameNumber(new UUID(0, 0), digits, now().minusDays(EnquiryRules.REPEAT_DAYS)).stream()
                .filter(v::canSee).map(e -> view(e, names)).toList();
        });
    }

    /** A walk-in, phone call or WhatsApp message, entered by the office. */
    public EnquiryView createManual(NewEnquiry req) {
        Viewer v = viewer();
        if (!v.canEdit()) throw new AccessDeniedException("Read-only access");
        if (req == null || req.fullName() == null || req.fullName().isBlank()) throw new BusinessLogicException("Enter the parent's name");
        String digits = EnquiryRules.mobileDigits(req.mobileNumber());
        if (digits == null) throw new BusinessLogicException("Enter a 10-digit mobile number");
        if (req.childDob() != null && req.childDob().isAfter(today())) throw new BusinessLogicException("The date of birth is in the future");
        UUID schoolId = v.headOffice() ? req.schoolId() : v.schoolId();
        return tenants.inMaster(() -> {
            if (schoolId != null && activeBranches().stream().noneMatch(b -> b.id().equals(schoolId))) throw new BusinessLogicException("Choose an active branch");
            Enquiry e = new Enquiry();
            e.setFullName(clean(req.fullName(), 255));
            e.setEmail(blankToNull(req.email()));
            e.setMobileNumber(digits);
            e.setSource(EnquiryRules.source(req.source() == null ? "WALK_IN" : req.source()));
            e.setChildName(clean(req.childName(), 150));
            e.setChildDob(req.childDob());
            applyClass(e, req.studentClass(), req.query());
            e.setSchoolId(schoolId);
            e.setStatus("NEW");
            e.setCreatedAt(now());
            e.setUpdatedAt(now());
            if (req.ownerUserId() != null) setOwner(e, req.ownerUserId());
            else if (!v.headOffice()) { e.setOwnerUserId(v.userId()); e.setOwnerName(v.name()); }
            if (req.nextFollowUp() != null) e.setNextFollowUp(checkFollowUp(req.nextFollowUp()));
            Enquiry saved = enquiries.save(e);
            event(saved, v.userId(), v.name(), EnquiryEvent.CREATED, "Added by the office · " + sourceLabel(saved.getSource()));
            flagRepeat(saved, v.userId(), v.name());
            return view(saved, branchNames());
        });
    }

    public Detail update(UUID id, Update u) {
        Viewer v = viewer();
        if (u == null) throw new BusinessLogicException("Nothing to change");
        tenants.inMaster(() -> {
            Enquiry e = visible(id, v);
            if (!v.canEdit(e)) throw new AccessDeniedException("Read-only access");
            List<String[]> log = new ArrayList<>();

            if (u.schoolId() != null && !u.schoolId().equals(e.getSchoolId())) {
                if (!v.canAssignBranch()) throw new AccessDeniedException("Only head office can move an enquiry to another branch");
                if (e.getConvertedStudentId() != null) throw new BusinessLogicException("This child is already admitted");
                Branch b = activeBranches().stream().filter(x -> x.id().equals(u.schoolId())).findFirst()
                    .orElseThrow(() -> new BusinessLogicException("Choose an active branch"));
                e.setSchoolId(b.id());
                e.setOwnerUserId(null);
                e.setOwnerName(null);
                log.add(new String[]{EnquiryEvent.BRANCH, "Sent to " + b.name()});
                tellBranch(b.id(), "Enquiry sent to your branch", e.getFullName() + " (" + Optional.ofNullable(e.getStudentClass()).orElse("admission")
                    + ") was passed to your branch by head office. Please call back within a day.");
            }
            if (u.studentClass() != null) {
                String c = u.studentClass().isBlank() ? null : EnquiryRules.className(u.studentClass());
                if (!u.studentClass().isBlank() && c == null) throw new BusinessLogicException("Choose Playgroup, Nursery, LKG or UKG");
                if (!Objects.equals(c, e.getStudentClass())) { e.setStudentClass(c); log.add(new String[]{EnquiryEvent.DETAILS, "Class: " + (c == null ? "not decided" : c)}); }
            }
            if (u.childName() != null) e.setChildName(clean(u.childName(), 150));
            if (u.childDob() != null) {
                LocalDate dob = u.childDob().isBlank() ? null : LocalDate.parse(u.childDob());
                if (dob != null && dob.isAfter(today())) throw new BusinessLogicException("The date of birth is in the future");
                e.setChildDob(dob);
            }
            if (u.source() != null && !u.source().isBlank()) e.setSource(EnquiryRules.source(u.source()));
            if (u.ownerUserId() != null) {
                UUID before = e.getOwnerUserId();
                if (u.ownerUserId().isBlank()) { e.setOwnerUserId(null); e.setOwnerName(null); }
                else setOwner(e, UUID.fromString(u.ownerUserId()));
                if (!Objects.equals(before, e.getOwnerUserId())) {
                    log.add(new String[]{EnquiryEvent.ASSIGNED, e.getOwnerName() == null ? "No one following up" : "Follow-up by " + e.getOwnerName()});
                    if (e.getOwnerUserId() != null && !e.getOwnerUserId().equals(v.userId()) && e.getSchoolId() != null) {
                        tellUsers(e.getSchoolId(), List.of(e.getOwnerUserId()), "Enquiry for you to follow up",
                            e.getFullName() + " (" + e.getMobileNumber() + ") was given to you by " + Optional.ofNullable(v.name()).orElse("the office") + ".");
                    }
                }
            }
            if (u.nextFollowUp() != null) {
                LocalDate next = u.nextFollowUp().isBlank() ? null : checkFollowUp(LocalDate.parse(u.nextFollowUp()));
                if (!Objects.equals(next, e.getNextFollowUp())) {
                    e.setNextFollowUp(next);
                    e.setRemindedOn(null);
                    log.add(new String[]{EnquiryEvent.FOLLOW_UP, next == null ? "Follow-up date cleared" : "Next follow-up " + next.format(DAY)});
                }
            }
            if (u.status() != null) {
                String to = EnquiryRules.checkStage(u.status());
                String from = EnquiryRules.stage(e.getStatus());
                if (!to.equals(from)) {
                    if ("ADMITTED".equals(to)) throw new BusinessLogicException("Use Admit to create the child's record; the enquiry is marked admitted then");
                    if ("ADMITTED".equals(from)) throw new BusinessLogicException("This child is already admitted");
                    String lost = null;
                    if ("CLOSED".equals(to)) {
                        lost = clean(u.lostReason(), 300);
                        if (lost == null) throw new BusinessLogicException("Say why the family didn't join");
                        e.setLostReason(lost);
                        e.setNextFollowUp(null);
                    } else {
                        e.setLostReason(null);
                    }
                    if (EnquiryRules.countsAsContact(from, to) && e.getFirstContactAt() == null) e.setFirstContactAt(now());
                    e.setStatus(to);
                    log.add(new String[]{EnquiryEvent.STAGE, EnquiryRules.STAGE_LABEL.get(to) + (lost == null ? "" : ": " + lost)});
                }
            }
            if (u.note() != null && !u.note().isBlank()) {
                String note = u.note().trim();
                if (note.length() > 1000) throw new BusinessLogicException("Keep the note under 1000 characters");
                if (e.getFirstContactAt() == null) e.setFirstContactAt(now());
                log.add(new String[]{EnquiryEvent.NOTE, note});
            }
            if (u.notes() != null) e.setNotes(u.notes().isBlank() ? null : u.notes().trim());
            e.setUpdatedAt(now());
            enquiries.save(e);
            for (String[] l : log) event(e, v.userId(), v.name(), l[0], l[1]);
        });
        return detail(id);
    }

    /**
     * Called after the branch admits the child from the enquiry: links the new record and closes the enquiry as admitted.
     * The caller is already in the branch's tenant context.
     */
    public void markAdmitted(UUID enquiryId, UUID schoolId, UUID studentId, String admissionNumber, String childName) {
        Viewer v = viewer();
        tenants.inMaster(() -> {
            Enquiry e = enquiries.findById(enquiryId).orElseThrow(() -> new ResourceNotFoundException("Enquiry not found"));
            if (e.getSchoolId() != null && !e.getSchoolId().equals(schoolId)) throw new BusinessLogicException("This enquiry belongs to another branch");
            if (!v.headOffice() && !schoolId.equals(v.schoolId())) throw new AccessDeniedException("Not your branch");
            if (e.getConvertedStudentId() != null) throw new BusinessLogicException("This enquiry is already admitted");
            e.setSchoolId(schoolId);
            e.setStatus("ADMITTED");
            e.setConvertedStudentId(studentId);
            e.setConvertedAt(now());
            e.setNextFollowUp(null);
            e.setLostReason(null);
            if (e.getFirstContactAt() == null) e.setFirstContactAt(now());
            e.setUpdatedAt(now());
            enquiries.save(e);
            event(e, v.userId(), v.name(), EnquiryEvent.CONVERTED, "Admitted " + (childName == null ? "" : childName + " ") + "as " + admissionNumber);
        });
    }

    /** Before admitting: the enquiry must be one this branch may convert. Returns it for the form. */
    public void checkConvertible(UUID enquiryId, UUID schoolId) {
        Viewer v = viewer();
        tenants.inMaster(() -> {
            Enquiry e = visible(enquiryId, v);
            if (!v.canEdit(e) && !(v.headOffice() && v.canEdit())) throw new AccessDeniedException("Read-only access");
            if (e.getSchoolId() != null && !e.getSchoolId().equals(schoolId)) throw new BusinessLogicException("This enquiry belongs to another branch");
            if (e.getConvertedStudentId() != null) throw new BusinessLogicException("This enquiry is already admitted");
        });
    }

    public List<Owner> owners(UUID schoolId) {
        Viewer v = viewer();
        if (schoolId == null) return List.of();
        if (!v.headOffice() && !schoolId.equals(v.schoolId())) throw new AccessDeniedException("Not your branch");
        if (v.headOffice() && v.branches().map(b -> !b.contains(schoolId)).orElse(false)) throw new AccessDeniedException("Not your branch");
        return tenants.inMaster(() -> users.findBySchoolId(schoolId).stream()
            .filter(u -> u.getStatus() == UserStatus.ACTIVE && OWNER_ROLES.stream().anyMatch(u::hasRole))
            .sorted(Comparator.comparing(EnquiryService::fullName, String.CASE_INSENSITIVE_ORDER))
            .map(u -> new Owner(u.getId(), fullName(u), u.getRole().name())).toList());
    }

    public Report report(LocalDate from, LocalDate to) {
        Viewer v = viewer();
        LocalDate end = to == null ? today() : to;
        LocalDate start = from == null ? end.minusDays(89) : from;
        if (start.isAfter(end)) throw new BusinessLogicException("The start date is after the end date");
        return tenants.inMaster(() -> {
            Map<UUID, String> names = branchNames();
            LocalDateTime now = now();
            LocalDate today = today();
            List<Enquiry> in = enquiries.findAllByOrderByCreatedAtDesc().stream().filter(v::canSee)
                .filter(e -> e.getCreatedAt() != null && !e.getCreatedAt().toLocalDate().isBefore(start) && !e.getCreatedAt().toLocalDate().isAfter(end))
                .toList();
            Map<Optional<UUID>, List<Enquiry>> byBranch = in.stream().collect(Collectors.groupingBy(e -> Optional.ofNullable(e.getSchoolId())));
            List<BranchRow> rows = new ArrayList<>();
            // Every branch the viewer can see gets a row, even with no enquiries: a branch with none is itself worth seeing.
            Set<UUID> visibleBranches = names.keySet().stream().filter(id -> v.headOffice() ? v.branches().map(b -> b.contains(id)).orElse(true) : id.equals(v.schoolId()))
                .filter(id -> activeBranches().stream().anyMatch(b -> b.id().equals(id)) || byBranch.containsKey(Optional.of(id))).collect(Collectors.toSet());
            for (UUID id : visibleBranches) rows.add(row(id, names.get(id), byBranch.getOrDefault(Optional.of(id), List.of()), now, today));
            if (byBranch.containsKey(Optional.<UUID>empty())) rows.add(row(null, "Not routed yet", byBranch.get(Optional.<UUID>empty()), now, today));
            rows.sort(Comparator.comparing(BranchRow::total).reversed().thenComparing(r -> r.branchName() == null ? "" : r.branchName()));
            List<SourceRow> sources = in.stream().collect(Collectors.groupingBy(e -> e.getSource() == null ? "WEBSITE" : e.getSource())).entrySet().stream()
                .map(en -> {
                    long total = en.getValue().size();
                    long admitted = en.getValue().stream().filter(e -> "ADMITTED".equals(e.getStatus())).count();
                    return new SourceRow(en.getKey(), total, admitted, pct(admitted, total));
                })
                .sorted(Comparator.comparing(SourceRow::total).reversed()).toList();
            return new Report(start, end, rows, row(null, "All branches", in, now, today), sources);
        });
    }

    public void delete(UUID id) {
        Viewer v = viewer();
        if (!v.canAssignBranch()) throw new AccessDeniedException("Only head office can delete an enquiry");
        tenants.inMaster(() -> {
            if (!enquiries.existsById(id)) throw new ResourceNotFoundException("Enquiry not found");
            events.deleteByEnquiryId(id);
            enquiries.deleteById(id);
        });
        if (auditLog != null) {
            try { auditLog.recordByCurrentUser(null, "ENQUIRY_DELETED", "ENQUIRY", id, Map.of()); } catch (RuntimeException ignored) { }
        }
    }

    // ------------------------------------------------------------------ reminders

    /**
     * Daily: owners hear about follow-ups due today or overdue; branch leads hear about new enquiries nobody has
     * called back within a day. Each goes once (follow-ups once a day, the late-call alert once per enquiry).
     */
    public int sendReminders() {
        LocalDate today = today();
        LocalDateTime now = now();
        return tenants.inMaster(() -> {
            int sent = 0;
            Map<UUID, List<Enquiry>> bySchool = enquiries.openRouted().stream().collect(Collectors.groupingBy(Enquiry::getSchoolId));
            for (Map.Entry<UUID, List<Enquiry>> en : bySchool.entrySet()) {
                UUID schoolId = en.getKey();
                List<UUID> leads = leadsOf(schoolId);
                Map<UUID, List<Enquiry>> due = new HashMap<>();
                List<Enquiry> late = new ArrayList<>();
                for (Enquiry e : en.getValue()) {
                    if (EnquiryRules.followUpDue(e.getStatus(), e.getNextFollowUp(), today) && !today.equals(e.getRemindedOn())) {
                        List<UUID> to = e.getOwnerUserId() != null ? List.of(e.getOwnerUserId()) : leads;
                        to.forEach(u -> due.computeIfAbsent(u, k -> new ArrayList<>()).add(e));
                        e.setRemindedOn(today);
                        enquiries.save(e);
                    }
                    if (e.getSlaAlertedAt() == null && EnquiryRules.firstResponseOverdue(e.getStatus(), e.getCreatedAt(), e.getFirstContactAt(), now)
                        && e.getFirstContactAt() == null) {
                        late.add(e);
                        e.setSlaAlertedAt(now);
                        enquiries.save(e);
                    }
                }
                for (Map.Entry<UUID, List<Enquiry>> d : due.entrySet()) {
                    List<Enquiry> list = d.getValue();
                    String names = list.stream().limit(3).map(Enquiry::getFullName).collect(Collectors.joining(", "));
                    tellUsers(schoolId, List.of(d.getKey()), list.size() == 1 ? "Enquiry follow-up due" : list.size() + " enquiry follow-ups due",
                        "Call back today: " + names + (list.size() > 3 ? " and " + (list.size() - 3) + " more" : "") + ".");
                    sent++;
                }
                if (!late.isEmpty()) {
                    String names = late.stream().limit(3).map(Enquiry::getFullName).collect(Collectors.joining(", "));
                    tellUsers(schoolId, leads, late.size() == 1 ? "Enquiry not called back" : late.size() + " enquiries not called back",
                        "Waiting more than a day: " + names + (late.size() > 3 ? " and " + (late.size() - 3) + " more" : "") + ". Families who hear back the same day join more often.");
                    sent++;
                }
            }
            return sent;
        });
    }

    // ------------------------------------------------------------------ old class values

    /**
     * Older enquiries could carry values that are not classes (e.g. "Franchise"). Move such values into the
     * question text so the class filter only offers real classes. Safe to run on every start.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void tidyClasses() {
        try {
            int n = tenants.inMaster(() -> {
                int changed = 0;
                for (Enquiry e : enquiries.findAll()) {
                    String raw = e.getStudentClass();
                    if (raw == null) continue;
                    String c = EnquiryRules.className(raw);
                    if (raw.equals(c)) continue;
                    e.setStudentClass(c);
                    if (c == null) e.setQuery("Asked about: " + raw + (e.getQuery() == null || e.getQuery().isBlank() ? "" : ". " + e.getQuery()));
                    enquiries.save(e);
                    changed++;
                }
                return changed;
            });
            if (n > 0) log.info("Enquiries: moved {} non-class value(s) out of the class field", n);
        } catch (RuntimeException ex) {
            log.warn("Enquiries: class tidy-up skipped: {}", ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ helpers

    private Enquiry visible(UUID id, Viewer v) {
        Enquiry e = enquiries.findById(id).orElseThrow(() -> new ResourceNotFoundException("Enquiry not found"));
        if (!v.canSee(e)) throw new ResourceNotFoundException("Enquiry not found");
        return e;
    }

    private void applyClass(Enquiry e, String asked, String query) {
        String c = EnquiryRules.className(asked);
        e.setStudentClass(c);
        String q = blankToNull(query);
        if (c == null && asked != null && !asked.isBlank()) q = "Asked about: " + asked.trim() + (q == null ? "" : ". " + q);
        e.setQuery(q);
    }

    private void flagRepeat(Enquiry e, UUID by, String byName) {
        List<Enquiry> earlier = repeatsOf(e).stream().filter(x -> x.getCreatedAt() != null && x.getCreatedAt().isBefore(e.getCreatedAt())).toList();
        if (earlier.isEmpty()) return;
        Enquiry last = earlier.get(0);
        e.setDuplicateOf(last.getId());
        enquiries.save(e);
        event(e, by, byName, EnquiryEvent.DETAILS, "Repeat enquiry: the same number asked on " + last.getCreatedAt().toLocalDate().format(DAY)
            + " (" + EnquiryRules.STAGE_LABEL.get(EnquiryRules.stage(last.getStatus())) + ")");
    }

    private List<Enquiry> repeatsOf(Enquiry e) {
        String digits = EnquiryRules.mobileDigits(e.getMobileNumber());
        if (digits == null) return List.of();
        return enquiries.sameNumber(e.getId(), digits, (e.getCreatedAt() == null ? now() : e.getCreatedAt()).minusDays(EnquiryRules.REPEAT_DAYS));
    }

    private void setOwner(Enquiry e, UUID userId) {
        if (e.getSchoolId() == null) throw new BusinessLogicException("Choose the branch first");
        AppUser u = users.findById(userId).filter(x -> e.getSchoolId().equals(x.getSchoolId()) && x.getStatus() == UserStatus.ACTIVE
            && OWNER_ROLES.stream().anyMatch(x::hasRole)).orElseThrow(() -> new BusinessLogicException("Choose someone from this branch's office"));
        e.setOwnerUserId(u.getId());
        e.setOwnerName(fullName(u));
    }

    private static LocalDate checkFollowUp(LocalDate d) {
        if (d.isBefore(today().minusDays(1))) throw new BusinessLogicException("The follow-up date is in the past");
        if (d.isAfter(today().plusDays(180))) throw new BusinessLogicException("Choose a follow-up date within six months");
        return d;
    }

    private void event(Enquiry e, UUID by, String byName, String type, String text) {
        events.save(new EnquiryEvent(e.getId(), now(), by, byName, type, text));
    }

    private List<UUID> leadsOf(UUID schoolId) {
        return users.findBySchoolId(schoolId).stream()
            .filter(u -> u.getStatus() == UserStatus.ACTIVE && BRANCH_WORKERS.stream().anyMatch(u::hasRole)).map(AppUser::getId).toList();
    }

    private void tellBranch(UUID schoolId, String title, String body) {
        tellUsers(schoolId, leadsOf(schoolId), title, body);
    }

    /** Notifications live in the branch's own database. */
    private void tellUsers(UUID schoolId, Collection<UUID> to, String title, String body) {
        if (notifications == null || to.isEmpty()) return;
        try {
            School school = schools.findById(schoolId).orElse(null);
            if (school == null) return;
            tenants.inTenant(school, () -> to.forEach(u -> notifications.notify(new NotificationMessage(schoolId, u, title, body, CATEGORY, LINK))));
        } catch (RuntimeException ex) {
            log.warn("Enquiry notice to branch {} failed: {}", schoolId, ex.getMessage());
        }
    }

    private Map<UUID, String> branchNames() {
        return schools.findAll().stream().collect(Collectors.toMap(School::getId, School::getName, (a, b) -> a));
    }

    private BranchRow row(UUID id, String name, List<Enquiry> list, LocalDateTime now, LocalDate today) {
        Map<String, Long> byStage = new LinkedHashMap<>();
        EnquiryRules.STAGES.forEach(s -> byStage.put(s, 0L));
        list.forEach(e -> byStage.merge(EnquiryRules.stage(e.getStatus()), 1L, Long::sum));
        long admitted = byStage.get("ADMITTED");
        long open = list.stream().filter(e -> EnquiryRules.isOpen(e.getStatus())).count();
        long late = list.stream().filter(e -> EnquiryRules.firstResponseOverdue(e.getStatus(), e.getCreatedAt(), e.getFirstContactAt(), now)).count();
        long due = list.stream().filter(e -> EnquiryRules.followUpDue(e.getStatus(), e.getNextFollowUp(), today)).count();
        Double median = EnquiryRules.median(list.stream().map(e -> EnquiryRules.responseHours(e.getCreatedAt(), e.getFirstContactAt())).toList());
        return new BranchRow(id, name, list.size(), byStage, admitted, pct(admitted, list.size()), open, late, due, median == null ? null : Math.round(median * 10) / 10.0);
    }

    private static Double pct(long part, long whole) {
        return whole == 0 ? null : Math.round(part * 1000.0 / whole) / 10.0;
    }

    private EnquiryView view(Enquiry e, Map<UUID, String> names) {
        LocalDateTime now = now();
        LocalDate today = today();
        String stage = EnquiryRules.stage(e.getStatus());
        return new EnquiryView(e.getId(), e.getFullName(), e.getEmail(), e.getMobileNumber(), e.getStudentClass(), e.getQuery(),
            stage, EnquiryRules.STAGE_LABEL.get(stage), e.getNotes(), e.getCreatedAt(), e.getUpdatedAt(),
            e.getSchoolId(), e.getSchoolId() == null ? null : names.get(e.getSchoolId()), e.getSource() == null ? "WEBSITE" : e.getSource(),
            e.getChildName(), e.getChildDob(), e.getOwnerUserId(), e.getOwnerName(), e.getNextFollowUp(), e.getLostReason(),
            e.getFirstContactAt(), e.getDuplicateOf(), e.getConvertedStudentId(), e.getConvertedAt(),
            EnquiryRules.ageDays(e.getCreatedAt(), today),
            EnquiryRules.firstResponseOverdue(stage, e.getCreatedAt(), e.getFirstContactAt(), now) && e.getFirstContactAt() == null,
            EnquiryRules.followUpDue(stage, e.getNextFollowUp(), today),
            EnquiryRules.responseHours(e.getCreatedAt(), e.getFirstContactAt()));
    }

    private static String sourceLabel(String s) {
        return switch (s == null ? "WEBSITE" : s) {
            case "WALK_IN" -> "Walk-in"; case "PHONE" -> "Phone call"; case "WHATSAPP" -> "WhatsApp"; case "REFERRAL" -> "Referral";
            case "SOCIAL" -> "Social media"; case "EVENT" -> "Event / camp"; case "OTHER" -> "Other"; default -> "Website";
        };
    }

    static String fullName(AppUser u) {
        return ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim();
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZONE);
    }

    private static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    private static String clean(String v, int max) {
        if (v == null || v.isBlank()) return null;
        String t = v.trim().replaceAll("\\s+", " ");
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}

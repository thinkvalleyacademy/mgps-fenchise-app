package com.mgps.headoffice.comms;

import com.mgps.common.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

/**
 * Head-office communication (#41). Under /head-office: circulars head office sends and the branches' help requests.
 * Under /branch: the same from a branch admin's or principal's side.
 */
@RestController
public class HoCommsController {
    private static final String HEAD_OFFICE = "hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL')";
    private static final String BRANCH_ADMIN = "hasAnyRole('SCHOOL_ADMIN', 'PRINCIPAL')";
    private final HoCircularService circulars;
    private final HoTicketService tickets;

    public HoCommsController(HoCircularService circulars, HoTicketService tickets) {
        this.circulars = circulars;
        this.tickets = tickets;
    }

    private static ResponseEntity<ApiResponse<?>> ok(Object data, String msg) {
        return ResponseEntity.ok(ApiResponse.success(data, msg));
    }

    @GetMapping("/head-office/circulars/options")
    @PreAuthorize(HEAD_OFFICE)
    public ResponseEntity<ApiResponse<?>> options() {
        return ok(Map.of("categories", HoCommsRules.CATEGORIES, "audiences", HoCommsRules.AUDIENCES,
            "ticketCategories", HoCommsRules.TICKET_CATEGORIES), "OK");
    }

    @GetMapping("/head-office/circulars")
    @PreAuthorize(HEAD_OFFICE)
    public ResponseEntity<ApiResponse<?>> circulars() { return ok(circulars.list(), "OK"); }

    @GetMapping("/head-office/circulars/{id}")
    @PreAuthorize(HEAD_OFFICE)
    public ResponseEntity<ApiResponse<?>> circular(@PathVariable UUID id) { return ok(circulars.detail(id), "OK"); }

    @PostMapping("/head-office/circulars")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> send(@RequestBody HoCircularService.Send body) { return ok(circulars.send(body), "Circular sent"); }

    @GetMapping("/head-office/help-requests")
    @PreAuthorize(HEAD_OFFICE)
    public ResponseEntity<ApiResponse<?>> requests(@RequestParam(required = false) String status) { return ok(tickets.all(status), "OK"); }

    @GetMapping("/head-office/help-requests/{id}")
    @PreAuthorize(HEAD_OFFICE)
    public ResponseEntity<ApiResponse<?>> request(@PathVariable UUID id) { return ok(tickets.hoThread(id), "OK"); }

    @PostMapping("/head-office/help-requests/{id}/reply")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> answer(@PathVariable UUID id, @RequestBody HoTicketService.Reply body) {
        return ok(tickets.hoReply(id, body), "Reply sent");
    }

    @GetMapping("/branch/circulars")
    @PreAuthorize(BRANCH_ADMIN)
    public ResponseEntity<ApiResponse<?>> myCirculars() { return ok(circulars.forMyBranch(), "OK"); }

    @PostMapping("/branch/circulars/{id}/acknowledge")
    @PreAuthorize(BRANCH_ADMIN)
    public ResponseEntity<ApiResponse<?>> acknowledge(@PathVariable UUID id) { return ok(circulars.acknowledge(id), "Acknowledged"); }

    @GetMapping("/branch/help-requests")
    @PreAuthorize(BRANCH_ADMIN)
    public ResponseEntity<ApiResponse<?>> myRequests() { return ok(tickets.mine(), "OK"); }

    @GetMapping("/branch/help-requests/{id}")
    @PreAuthorize(BRANCH_ADMIN)
    public ResponseEntity<ApiResponse<?>> myRequest(@PathVariable UUID id) { return ok(tickets.myThread(id), "OK"); }

    @PostMapping("/branch/help-requests")
    @PreAuthorize(BRANCH_ADMIN)
    public ResponseEntity<ApiResponse<?>> raise(@RequestBody HoTicketService.Raise body) { return ok(tickets.raise(body), "Sent to head office"); }

    @PostMapping("/branch/help-requests/{id}/reply")
    @PreAuthorize(BRANCH_ADMIN)
    public ResponseEntity<ApiResponse<?>> branchReply(@PathVariable UUID id, @RequestBody HoTicketService.Reply body) {
        return ok(tickets.branchReply(id, body), "Sent");
    }
}

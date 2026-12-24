package com.mgps.mail;

import com.mgps.common.dto.ApiResponse;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.util.PiiMasking;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/** Head office checks that email works, and can send last month's summary on demand. */
@RestController
public class MailController {

    private final MailService mail;
    private final MonthlyReportMailer monthly;

    public MailController(MailService mail, MonthlyReportMailer monthly) {
        this.mail = mail;
        this.monthly = monthly;
    }

    @GetMapping("/head-office/email")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> status() {
        return ResponseEntity.ok(ApiResponse.success(Map.of("enabled", mail.enabled()), "Email status"));
    }

    /** Sends a test email to the signed-in super admin's own address. */
    @PostMapping("/head-office/email/test")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> test(@AuthenticationPrincipal AuthenticatedUser me) {
        if (!mail.enabled()) throw new BusinessLogicException("Email is not set up on the server yet.");
        boolean ok = mail.send(me.getUsername(), "Test email from the Think Valley Academy Franchise Console",
            List.of("If you can read this, the portal can send email: invites, password resets, invoices and monthly summaries will arrive by email."),
            "Open the portal", mail.url("/"));
        if (!ok) throw new BusinessLogicException("The email relay did not accept the message. Check the email settings on the server.");
        return ResponseEntity.ok(ApiResponse.success(Map.of("sentTo", PiiMasking.maskEmail(me.getUsername())), "Test email sent"));
    }

    /** Sends a month's summary emails now (default: last month). */
    @PostMapping("/head-office/email/monthly-report")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> monthlyNow(@RequestParam(required = false) String month) {
        if (!mail.enabled()) throw new BusinessLogicException("Email is not set up on the server yet.");
        YearMonth m;
        try {
            m = month == null || month.isBlank() ? YearMonth.now().minusMonths(1) : YearMonth.parse(month);
        } catch (RuntimeException ex) {
            throw new BusinessLogicException("Give the month as YYYY-MM, like 2026-11");
        }
        return ResponseEntity.ok(ApiResponse.success(monthly.send(m), "Monthly summaries sent"));
    }
}

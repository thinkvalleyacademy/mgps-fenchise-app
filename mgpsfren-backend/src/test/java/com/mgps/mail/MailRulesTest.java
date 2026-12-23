package com.mgps.mail;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MailRulesTest {

    @SuppressWarnings("unchecked")
    private static MailService service(String host, String from, JavaMailSender sender) {
        ObjectProvider<JavaMailSender> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(sender);
        when(p.getObject()).thenReturn(sender);
        return new MailService(p, host, from, "MGPS School Portal", "https://portal.example/");
    }

    @Test
    void emailIsOffWithoutHostOrSender() {
        JavaMailSender sender = mock(JavaMailSender.class);
        assertThat(service("", "a@b.in", sender).enabled()).isFalse();
        assertThat(service("smtp.x", "", sender).enabled()).isFalse();
        assertThat(service("smtp.x", "a@b.in", sender).enabled()).isTrue();
        assertThat(service("", "a@b.in", sender).send("x@y.in", "Hi", List.of("p"))).isFalse();
        verifyNoInteractions(sender);
    }

    @Test
    void linksAreAbsoluteAndBodiesEscaped() {
        MailService m = service("smtp.x", "a@b.in", mock(JavaMailSender.class));
        assertThat(m.url("/set-password?token=t")).isEqualTo("https://portal.example/set-password?token=t");
        String html = MailService.html("Hi <b>", List.of("Tom & <script>"), "Go", "https://p/x?a=1&b=2");
        assertThat(html).contains("Hi &lt;b&gt;").contains("Tom &amp; &lt;script&gt;").doesNotContain("<script>");
        assertThat(MailService.text(List.of("one"), "Go", "https://p")).contains("one").contains("Go: https://p");
    }

    @Test
    void badAddressesAreSkipped() {
        assertThat(MailService.looksLikeEmail("a@b.in")).isTrue();
        assertThat(MailService.looksLikeEmail("not an email")).isFalse();
        assertThat(MailService.looksLikeEmail(null)).isFalse();
    }

    @Test
    void monthlySummaryHasTotalsOnly() {
        var m = new MonthlyReportMailer.BranchMonth("Sonbhadra", 48, 2, 1, 91.04, new BigDecimal("868400"),
            new BigDecimal("1003200"), new BigDecimal("134800"), 16, 5, 1);
        List<String> body = MonthlyReportMailer.branchBody(m, YearMonth.of(2026, 11));
        assertThat(body.get(0)).isEqualTo("Here is November 2026 at Sonbhadra.");
        assertThat(String.join("\n", body)).contains("48 on roll (2 joined, 1 left)").contains("91%")
            .contains("₹8,68,400 collected of ₹10,03,200").contains("₹1,34,800 still due from 16 children");
        var none = new MonthlyReportMailer.BranchMonth("X", 0, 0, 0, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, 0);
        assertThat(String.join("\n", MonthlyReportMailer.branchBody(none, YearMonth.of(2026, 11))))
            .contains("no registers were taken").contains("nothing still due");
        List<String> ho = MonthlyReportMailer.headOfficeBody(List.of(m, none), YearMonth.of(2026, 11));
        assertThat(ho.get(1)).startsWith("All branches: 48 children");
    }
}

package com.mgps.mail;

import com.mgps.common.util.PiiMasking;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Outgoing email through the configured SMTP relay (Brevo in production).
 *
 * Email is optional: with no MAIL_HOST or MAIL_FROM the app keeps working and every send
 * is skipped, so callers never need to check first unless they want to show a button.
 * Sending never throws to the caller: a failed email must not undo the action it reports on.
 */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final ObjectProvider<JavaMailSender> sender;
    private final String host;
    private final String from;
    private final String fromName;
    private final String publicUrl;

    public MailService(ObjectProvider<JavaMailSender> sender,
                       @Value("${spring.mail.host:}") String host,
                       @Value("${app.mail.from:}") String from,
                       @Value("${app.mail.from-name:Think Valley Academy Franchise Console}") String fromName,
                       @Value("${app.mail.public-url:https://mgpsfren.thinkvalleysoftwares.in}") String publicUrl) {
        this.sender = sender;
        this.host = host == null ? "" : host.trim();
        this.from = from == null ? "" : from.trim();
        this.fromName = fromName;
        this.publicUrl = publicUrl == null ? "" : publicUrl.replaceAll("/+$", "");
    }

    /** True when an SMTP relay and a sender address are configured. */
    public boolean enabled() {
        return !host.isEmpty() && !from.isEmpty() && sender.getIfAvailable() != null;
    }

    /** Absolute link into the app, e.g. url("/set-password?token=…"). */
    public String url(String path) {
        return publicUrl + (path.startsWith("/") ? path : "/" + path);
    }

    public static boolean looksLikeEmail(String s) {
        return s != null && EMAIL.matcher(s.trim()).matches();
    }

    /**
     * Sends one plain email. {@code paragraphs} become the text body; a button is added when
     * {@code buttonText} and {@code buttonUrl} are given. Returns whether the relay accepted it.
     */
    public boolean send(String to, String subject, List<String> paragraphs, String buttonText, String buttonUrl) {
        if (!enabled()) return false;
        if (!looksLikeEmail(to)) {
            log.info("Email '{}' skipped: no valid address", subject);
            return false;
        }
        try {
            JavaMailSender mail = sender.getObject();
            MimeMessage message = mail.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            h.setFrom(new InternetAddress(from, fromName, StandardCharsets.UTF_8.name()));
            h.setTo(to.trim());
            h.setSubject(subject);
            h.setText(text(paragraphs, buttonText, buttonUrl), html(subject, paragraphs, buttonText, buttonUrl));
            mail.send(message);
            log.info("Email '{}' sent to {}", subject, PiiMasking.maskEmail(to));
            return true;
        } catch (Exception ex) {
            log.warn("Email '{}' to {} failed: {}", subject, PiiMasking.maskEmail(to), ex.getMessage());
            return false;
        }
    }

    public boolean send(String to, String subject, List<String> paragraphs) {
        return send(to, subject, paragraphs, null, null);
    }

    static String text(List<String> paragraphs, String buttonText, String buttonUrl) {
        StringBuilder b = new StringBuilder();
        for (String p : paragraphs) b.append(p).append("\n\n");
        if (buttonUrl != null) b.append(buttonText == null ? "Open" : buttonText).append(": ").append(buttonUrl).append("\n\n");
        b.append("— Think Valley Academy Franchise Console");
        return b.toString();
    }

    static String html(String title, List<String> paragraphs, String buttonText, String buttonUrl) {
        StringBuilder b = new StringBuilder();
        b.append("<!doctype html><html><body style=\"margin:0;background:#f4f6f8;font-family:Arial,Helvetica,sans-serif;color:#1f2933\">")
         .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\"><tr><td align=\"center\" style=\"padding:24px 12px\">")
         .append("<table role=\"presentation\" width=\"100%\" style=\"max-width:560px;background:#ffffff;border-radius:10px;padding:28px\" cellpadding=\"0\" cellspacing=\"0\"><tr><td>")
         .append("<h1 style=\"font-size:20px;margin:0 0 16px\">").append(esc(title)).append("</h1>");
        for (String p : paragraphs) {
            b.append("<p style=\"font-size:15px;line-height:1.55;margin:0 0 14px\">").append(esc(p).replace("\n", "<br>")).append("</p>");
        }
        if (buttonUrl != null) {
            b.append("<p style=\"margin:22px 0\"><a href=\"").append(esc(buttonUrl))
             .append("\" style=\"background:#1a73e8;color:#ffffff;text-decoration:none;padding:12px 20px;border-radius:6px;font-weight:bold;display:inline-block\">")
             .append(esc(buttonText == null ? "Open" : buttonText)).append("</a></p>")
             .append("<p style=\"font-size:12px;color:#6b7785;margin:0 0 14px\">If the button does not work, copy this link: ").append(esc(buttonUrl)).append("</p>");
        }
        b.append("<p style=\"font-size:12px;color:#6b7785;margin:24px 0 0\">Think Valley Academy Franchise Console</p>")
         .append("</td></tr></table></td></tr></table></body></html>");
        return b.toString();
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s);
    }
}

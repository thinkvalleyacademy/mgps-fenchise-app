package com.mgps.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgps.common.util.PiiMasking;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ActivityLogService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public ActivityLogService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public void record(UUID schoolId, UUID actorUserId, String actorEmail, String action,
                       String entityType, UUID entityId, Map<String, ?> details) {
        ensureTable();
        jdbcTemplate.update("""
            INSERT INTO app_activity_logs
                (id, school_id, actor_user_id, actor_email, action, entity_type, entity_id, details, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS JSONB), ?)
            """,
            UUID.randomUUID(), schoolId, actorUserId, PiiMasking.maskEmail(actorEmail), action, entityType,
            entityId != null ? entityId.toString() : null, toJson(details), LocalDateTime.now());
    }

    /**
     * Records an action by the signed-in user in the current database. Never throws: a
     * failed audit write is logged and must not undo what the user asked for.
     */
    public void recordByCurrentUser(UUID schoolId, String action, String entityType, UUID entityId, Map<String, ?> details) {
        try {
            var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            UUID actorId = auth != null && auth.getPrincipal() instanceof com.mgps.user.security.AuthenticatedUser user
                ? user.getUserId() : null;
            UUID school = schoolId != null ? schoolId
                : auth != null && auth.getPrincipal() instanceof com.mgps.user.security.AuthenticatedUser user ? user.getSchoolId() : null;
            record(school, actorId, auth != null ? auth.getName() : null, action, entityType, entityId, details);
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger(ActivityLogService.class)
                .warn("Could not record {} for {} {}", action, entityType, entityId, ex);
        }
    }

    public List<ActivityLogRecord> findRecent(int limit) {
        ensureTable();
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return jdbcTemplate.query("""
            SELECT id, school_id, actor_user_id, actor_email, action, entity_type, entity_id,
                   details::text, created_at
            FROM app_activity_logs
            ORDER BY created_at DESC
            LIMIT ?
            """, (rs, rowNum) -> new ActivityLogRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("school_id", UUID.class),
                rs.getObject("actor_user_id", UUID.class),
                rs.getString("actor_email"),
                rs.getString("action"),
                rs.getString("entity_type"),
                rs.getString("entity_id"),
                rs.getString("details"),
                rs.getTimestamp("created_at").toLocalDateTime()
            ), safeLimit);
    }

    /**
     * Recent activity with optional filters, newest first. {@code action} matches as a
     * case-insensitive prefix (e.g. "USER_" for all user events).
     */
    public List<ActivityLogRecord> search(UUID schoolId, String action, int limit) {
        return search(schoolId, action, null, null, null, limit);
    }

    /** As above, within [from, to) and, for paging, older than {@code before}. */
    public List<ActivityLogRecord> search(UUID schoolId, String action, LocalDateTime from, LocalDateTime to,
                                          LocalDateTime before, int limit) {
        ensureTable();
        int safeLimit = Math.max(1, Math.min(limit, 500));
        StringBuilder sql = new StringBuilder("""
            SELECT id, school_id, actor_user_id, actor_email, action, entity_type, entity_id,
                   details::text, created_at
            FROM app_activity_logs
            WHERE 1 = 1
            """);
        List<Object> args = new java.util.ArrayList<>();
        if (schoolId != null) {
            sql.append(" AND school_id = ?");
            args.add(schoolId);
        }
        if (action != null && !action.isBlank()) {
            sql.append(" AND UPPER(action) LIKE ?");
            args.add(action.trim().toUpperCase().replace("%", "").replace("_", "\\_") + "%");
        }
        if (from != null) { sql.append(" AND created_at >= ?"); args.add(java.sql.Timestamp.valueOf(from)); }
        if (to != null) { sql.append(" AND created_at < ?"); args.add(java.sql.Timestamp.valueOf(to)); }
        if (before != null) { sql.append(" AND created_at < ?"); args.add(java.sql.Timestamp.valueOf(before)); }
        sql.append(" ORDER BY created_at DESC LIMIT ?");
        args.add(safeLimit);
        return jdbcTemplate.query(sql.toString(), (rs, rowNum) -> new ActivityLogRecord(
            rs.getObject("id", UUID.class),
            rs.getObject("school_id", UUID.class),
            rs.getObject("actor_user_id", UUID.class),
            rs.getString("actor_email"),
            rs.getString("action"),
            rs.getString("entity_type"),
            rs.getString("entity_id"),
            rs.getString("details"),
            rs.getTimestamp("created_at").toLocalDateTime()
        ), args.toArray());
    }

    private void ensureTable() {
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS app_activity_logs (
                id UUID PRIMARY KEY,
                school_id UUID,
                actor_user_id UUID,
                actor_email VARCHAR(255),
                action VARCHAR(100) NOT NULL,
                entity_type VARCHAR(100),
                entity_id VARCHAR(255),
                details JSONB,
                created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """);
        jdbcTemplate.execute("""
            CREATE INDEX IF NOT EXISTS idx_app_activity_logs_school_created
            ON app_activity_logs(school_id, created_at DESC)
            """);
    }

    private String toJson(Map<String, ?> details) {
        try {
            Map<String, Object> out = new java.util.LinkedHashMap<>();
            if (details != null) out.putAll(details);
            String ip = clientIp();
            if (ip != null && !out.containsKey("ip")) out.put("ip", ip);
            return objectMapper.writeValueAsString(out);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Unable to serialize activity details", ex);
        }
    }

    /** Where the request came from: Cloudflare's header first, then the first forwarded address. */
    static String clientIp() {
        try {
            var attrs = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
            if (!(attrs instanceof org.springframework.web.context.request.ServletRequestAttributes sra)) return null;
            var req = sra.getRequest();
            String ip = req.getHeader("CF-Connecting-IP");
            if (ip == null || ip.isBlank()) {
                String fwd = req.getHeader("X-Forwarded-For");
                ip = fwd != null && !fwd.isBlank() ? fwd.split(",")[0].trim() : req.getRemoteAddr();
            }
            return ip == null || ip.length() > 64 ? null : ip;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public record ActivityLogRecord(
        UUID id,
        UUID schoolId,
        UUID actorUserId,
        String actorEmail,
        String action,
        String entityType,
        String entityId,
        String details,
        LocalDateTime createdAt
    ) {
    }
}

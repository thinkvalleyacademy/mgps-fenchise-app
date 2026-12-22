package com.mgps.school.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.school.entity.School;
import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Suspended and inactive branches are closed to everyone who works or studies there (#43): no new
 * sign-ins, no token refresh, and current sessions stop within half a minute. Head office is unaffected.
 */
@Component
public class SchoolAccessGate {
    private static final long TTL_MS = 30_000;

    private record Entry(SchoolStatus status, String name, long at) {}

    private final SchoolRepository schools;
    private final TenantExecutionService tenants;
    private final Map<UUID, Entry> cache = new ConcurrentHashMap<>();

    public SchoolAccessGate(SchoolRepository schools, TenantExecutionService tenants) {
        this.schools = schools;
        this.tenants = tenants;
    }

    public boolean isOpen(UUID schoolId) {
        return schoolId == null || lookup(schoolId).map(e -> e.status() == SchoolStatus.ACTIVE).orElse(true);
    }

    /** For sign-in: a plain message the branch's staff and parents can act on. */
    public void assertOpen(UUID schoolId) {
        if (schoolId == null) return;
        lookup(schoolId).ifPresent(e -> {
            if (e.status() == SchoolStatus.SUSPENDED) {
                throw new BusinessLogicException(e.name() + " is on hold at the moment, so sign-in is paused. Please contact the school or head office.");
            }
            if (e.status() == SchoolStatus.INACTIVE) {
                throw new BusinessLogicException(e.name() + " is closed on this app. Please contact head office.");
            }
        });
    }

    public void forget(UUID schoolId) {
        cache.remove(schoolId);
    }

    private Optional<Entry> lookup(UUID schoolId) {
        Entry e = cache.get(schoolId);
        long now = System.currentTimeMillis();
        if (e != null && now - e.at() < TTL_MS) return Optional.of(e);
        Optional<School> s = tenants.inMaster(() -> schools.findById(schoolId));
        if (s.isEmpty()) return Optional.empty();
        Entry fresh = new Entry(s.get().getStatus() == null ? SchoolStatus.ACTIVE : s.get().getStatus(), s.get().getName(), now);
        cache.put(schoolId, fresh);
        return Optional.of(fresh);
    }
}

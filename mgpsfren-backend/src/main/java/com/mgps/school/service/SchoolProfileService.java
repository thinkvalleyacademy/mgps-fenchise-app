package com.mgps.school.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.school.SchoolProfileRules;
import com.mgps.school.dto.SchoolProfile;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** A branch's onboarding details: checked, normalised and kept unique (#43). */
@Service
public class SchoolProfileService {
    private static final Logger log = LoggerFactory.getLogger(SchoolProfileService.class);

    private final SchoolRepository schools;
    private final TenantExecutionService tenants;

    public SchoolProfileService(SchoolRepository schools, TenantExecutionService tenants) {
        this.schools = schools;
        this.tenants = tenants;
    }

    /** Copies checked values onto the school. On create every field is set; on update only those sent. */
    public void apply(School school, SchoolProfile p, boolean creating) {
        if (p == null) {
            if (creating) {
                school.setCode(suggest(school.getCity(), school.getName(), school.getId()));
                school.setTimezone(SchoolProfileRules.DEFAULT_TIMEZONE);
                school.setLanguage(SchoolProfileRules.DEFAULT_LANGUAGE);
            }
            return;
        }
        if (creating || p.getCode() != null) {
            String code = p.getCode() == null || p.getCode().isBlank() ? suggest(school.getCity(), school.getName(), school.getId()) : SchoolProfileRules.code(p.getCode());
            schools.findByCodeIgnoreCase(code).filter(other -> !other.getId().equals(school.getId())).ifPresent(other -> {
                throw new BusinessLogicException("The code " + code + " is already used by " + other.getName());
            });
            school.setCode(code);
        }
        if (creating || p.getOwnerName() != null) school.setOwnerName(SchoolProfileRules.text(p.getOwnerName(), 150));
        if (creating || p.getOwnerPhone() != null) school.setOwnerPhone(SchoolProfileRules.phone(p.getOwnerPhone(), "The owner's phone"));
        if (creating || p.getOwnerEmail() != null) school.setOwnerEmail(SchoolProfileRules.email(p.getOwnerEmail(), "The owner's email"));
        if (creating || p.getPrincipalName() != null) school.setPrincipalName(SchoolProfileRules.text(p.getPrincipalName(), 150));
        if (creating || p.getTerritory() != null) school.setTerritory(SchoolProfileRules.text(p.getTerritory(), 100));
        if (creating || p.getGstin() != null) school.setGstin(SchoolProfileRules.gstin(p.getGstin()));
        if (creating || p.getCapacity() != null) school.setCapacity(SchoolProfileRules.capacity(p.getCapacity() != null && p.getCapacity() == 0 && !creating ? null : p.getCapacity()));
        if (creating || p.getTimezone() != null) school.setTimezone(SchoolProfileRules.timezone(p.getTimezone()));
        if (creating || p.getLanguage() != null) school.setLanguage(SchoolProfileRules.language(p.getLanguage()));
    }

    public static SchoolProfile toProfile(School s) {
        SchoolProfile p = new SchoolProfile();
        p.setCode(s.getCode());
        p.setOwnerName(s.getOwnerName());
        p.setOwnerPhone(s.getOwnerPhone());
        p.setOwnerEmail(s.getOwnerEmail());
        p.setPrincipalName(s.getPrincipalName());
        p.setTerritory(s.getTerritory());
        p.setGstin(s.getGstin());
        p.setCapacity(s.getCapacity());
        p.setTimezone(s.getTimezone() == null ? SchoolProfileRules.DEFAULT_TIMEZONE : s.getTimezone());
        p.setLanguage(s.getLanguage() == null ? SchoolProfileRules.DEFAULT_LANGUAGE : s.getLanguage());
        p.setStatusReason(s.getStatusReason());
        p.setStatusChangedAt(s.getStatusChangedAt());
        p.setStatusChangedBy(s.getStatusChangedBy());
        return p;
    }

    public String suggest(String city, String name, UUID self) {
        return SchoolProfileRules.suggestCode(city, name,
            c -> schools.findByCodeIgnoreCase(c).filter(o -> self == null || !o.getId().equals(self)).isPresent());
    }

    /** Is a code free (for the form), and a suggestion when it isn't or none was typed. */
    public java.util.Map<String, Object> check(String code, String city, String name, UUID self) {
        return tenants.inMaster(() -> {
            java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
            String suggestion = suggest(city, name, self);
            if (code == null || code.isBlank()) {
                out.put("available", true);
            } else {
                try {
                    String c = SchoolProfileRules.code(code);
                    var other = schools.findByCodeIgnoreCase(c).filter(o -> self == null || !o.getId().equals(self));
                    out.put("code", c);
                    out.put("available", other.isEmpty());
                    other.ifPresent(o -> out.put("usedBy", o.getName()));
                } catch (BusinessLogicException ex) {
                    out.put("available", false);
                    out.put("problem", ex.getMessage());
                }
            }
            out.put("suggestion", suggestion);
            return out;
        });
    }

    /** Branches made before codes existed get one from their city. Safe to run on every start. */
    @EventListener(ApplicationReadyEvent.class)
    public void backfillCodes() {
        try {
            int n = tenants.inMaster(() -> {
                int count = 0;
                for (School s : schools.findAll()) {
                    if (s.getCode() != null && !s.getCode().isBlank()) continue;
                    s.setCode(suggest(s.getCity(), s.getName(), s.getId()));
                    schools.save(s);
                    count++;
                }
                return count;
            });
            if (n > 0) log.info("Schools: gave {} branch(es) a school code", n);
        } catch (RuntimeException ex) {
            log.warn("Schools: code backfill skipped: {}", ex.getMessage());
        }
    }
}

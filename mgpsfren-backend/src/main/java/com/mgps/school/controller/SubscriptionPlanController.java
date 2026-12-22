package com.mgps.school.controller;

import com.mgps.common.dto.ApiResponse;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.school.dto.SubscriptionPlanDTO;
import com.mgps.school.dto.SubscriptionPlanRequestDTO;
import com.mgps.school.entity.SubscriptionPlan;
import com.mgps.school.repository.SubscriptionPlanRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * REST Controller for Subscription Plan Management
 */
@RestController
@RequestMapping("/subscription-plans")
public class SubscriptionPlanController {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionPlanController.class);

    @Autowired
    private SubscriptionPlanRepository subscriptionPlanRepository;

    /**
     * Get all active subscription plans
     * GET /api/subscription-plans
     */
    @Autowired
    private com.mgps.school.repository.SchoolRepository schoolRepository;

    /** Active plans; head office also sees retired ones with ?all=true, and how many branches are on each. */
    @GetMapping
    public ResponseEntity<ApiResponse<?>> getAllPlans(@RequestParam(defaultValue = "false") boolean all) {
        java.util.Map<UUID, Long> counts = schoolRepository.findAllWithSubscriptionPlan().stream()
            .filter(s -> s.getSubscriptionPlan() != null)
            .collect(java.util.stream.Collectors.groupingBy(s -> s.getSubscriptionPlan().getId(), java.util.stream.Collectors.counting()));
        List<SubscriptionPlanDTO> plans = subscriptionPlanRepository.findAll().stream()
                .filter(p -> all || Boolean.TRUE.equals(p.getIsActive()))
                .sorted(java.util.Comparator.comparing(SubscriptionPlan::getMonthlyPrice, java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())))
                .map(p -> { SubscriptionPlanDTO d = SubscriptionPlanDTO.from(p); d.setBranchCount(counts.getOrDefault(p.getId(), 0L)); return d; })
                .toList();
        return ResponseEntity.ok(ApiResponse.success(plans, "Subscription plans retrieved successfully"));
    }

    /** Checks and copies the editable fields; on create every field is required. */
    private void apply(SubscriptionPlan plan, SubscriptionPlanRequestDTO dto, boolean creating) {
        if (creating || dto.getPlanName() != null) {
            String name = dto.getPlanName() == null ? "" : dto.getPlanName().trim().replaceAll("\\s+", " ");
            if (name.length() < 2 || name.length() > 60) throw new com.mgps.common.exception.BusinessLogicException("Give the plan a name (2–60 characters)");
            subscriptionPlanRepository.findAll().stream()
                .filter(o -> !o.getId().equals(plan.getId()) && o.getPlanName().equalsIgnoreCase(name)).findAny()
                .ifPresent(o -> { throw new com.mgps.common.exception.BusinessLogicException("There is already a plan called " + o.getPlanName()); });
            plan.setPlanName(name);
        }
        if (dto.getDescription() != null) plan.setDescription(dto.getDescription().trim());
        if (dto.getFeatures() != null) plan.setFeatures(dto.getFeatures().trim());
        if (creating || dto.getMaxStudents() != null) plan.setMaxStudents(limit(dto.getMaxStudents(), "students"));
        if (creating || dto.getMaxStaff() != null) plan.setMaxStaff(limit(dto.getMaxStaff(), "staff"));
        if (creating || dto.getMaxUsers() != null) plan.setMaxUsers(limit(dto.getMaxUsers(), "app users"));
        if (creating || dto.getMonthlyPrice() != null) {
            BigDecimal price;
            try { price = new BigDecimal(dto.getMonthlyPrice() == null ? "" : dto.getMonthlyPrice().trim()); }
            catch (NumberFormatException e) { throw new com.mgps.common.exception.BusinessLogicException("Enter the monthly price in rupees"); }
            if (price.signum() < 0 || price.compareTo(new BigDecimal("1000000")) > 0) throw new com.mgps.common.exception.BusinessLogicException("The monthly price should be between ₹0 and ₹10,00,000");
            plan.setMonthlyPrice(price.setScale(2, java.math.RoundingMode.HALF_UP));
        }
        if (creating || dto.getBillingCycle() != null) plan.setBillingCycle(com.mgps.billing.BillingRules.Cycle.of(dto.getBillingCycle()).name());
        if (creating || dto.getTrialDays() != null) plan.setTrialDays(com.mgps.billing.BillingRules.trialDays(dto.getTrialDays()));
        if (creating || dto.getGstRate() != null) {
            BigDecimal r;
            try { r = dto.getGstRate() == null || dto.getGstRate().isBlank() ? null : new BigDecimal(dto.getGstRate().trim()); }
            catch (NumberFormatException e) { throw new com.mgps.common.exception.BusinessLogicException("GST rate should be a number"); }
            plan.setGstRate(com.mgps.billing.BillingRules.gstRate(r));
        }
        if (dto.getModules() != null) {
            List<String> mods = dto.getModules().stream().map(String::trim).filter(m -> !m.isEmpty()).distinct().toList();
            plan.setModules(String.join("\n", mods));
        }
        if (dto.getIsActive() != null) plan.setIsActive(dto.getIsActive());
    }

    private static Integer limit(Integer v, String what) {
        if (v == null || v < 1 || v > 100000) throw new com.mgps.common.exception.BusinessLogicException("Set the most " + what + " a branch can have (1–100000)");
        return v;
    }

    @GetMapping("/modules")
    public ResponseEntity<ApiResponse<?>> modules() {
        return ResponseEntity.ok(ApiResponse.success(java.util.Map.of(
            "modules", com.mgps.billing.BillingRules.MODULES,
            "cycles", java.util.Arrays.stream(com.mgps.billing.BillingRules.Cycle.values())
                .map(c -> java.util.Map.of("value", c.name(), "label", c.label, "months", c.months)).toList()), "Plan options"));
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> createPlan(@RequestBody SubscriptionPlanRequestDTO dto) {
        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setId(UUID.randomUUID());
        apply(plan, dto, true);
        if (plan.getIsActive() == null) plan.setIsActive(true);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success(SubscriptionPlanDTO.from(subscriptionPlanRepository.save(plan)), "Plan created"));
    }

    @PutMapping("/{planId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> updatePlan(@PathVariable UUID planId, @RequestBody SubscriptionPlanRequestDTO dto) {
        SubscriptionPlan plan = subscriptionPlanRepository.findById(planId)
            .orElseThrow(() -> new ResourceNotFoundException("Subscription plan not found"));
        if (Boolean.FALSE.equals(dto.getIsActive()) && schoolRepository.findAllWithSubscriptionPlan().stream()
                .anyMatch(s -> s.getSubscriptionPlan() != null && s.getSubscriptionPlan().getId().equals(planId))) {
            throw new com.mgps.common.exception.BusinessLogicException("Branches are still on this plan. Move them to another plan before retiring it.");
        }
        apply(plan, dto, false);
        return ResponseEntity.ok(ApiResponse.success(SubscriptionPlanDTO.from(subscriptionPlanRepository.save(plan)), "Plan updated"));
    }
}

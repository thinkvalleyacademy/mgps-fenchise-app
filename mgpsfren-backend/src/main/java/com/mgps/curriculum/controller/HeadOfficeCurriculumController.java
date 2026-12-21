package com.mgps.curriculum.controller;

import com.mgps.common.dto.ApiResponse;
import com.mgps.curriculum.dto.CurriculumDtos.*;
import com.mgps.curriculum.entity.CurriculumTrack;
import com.mgps.curriculum.service.HeadOfficeCurriculumService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.DayOfWeek;
import java.util.List;

/**
 * Head office curriculum: edit the draft, publish numbered releases, push them to branches and
 * see each branch's adoption. Master-database endpoints, for super admins only.
 */
@RestController
@RequestMapping("/head-office/curriculum")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class HeadOfficeCurriculumController {

    private final HeadOfficeCurriculumService service;

    public HeadOfficeCurriculumController(HeadOfficeCurriculumService service) {
        this.service = service;
    }

    @GetMapping("/template")
    public ResponseEntity<ApiResponse<TemplateOverview>> overview() {
        return ResponseEntity.ok(ApiResponse.success(service.overview(), "Curriculum template retrieved"));
    }

    @GetMapping("/template/{track}/weeks/{weekNo}")
    public ResponseEntity<ApiResponse<TemplateWeek>> week(@PathVariable CurriculumTrack track, @PathVariable int weekNo) {
        return ResponseEntity.ok(ApiResponse.success(service.week(track, weekNo), "Week retrieved"));
    }

    @PutMapping("/template/{track}/weeks/{weekNo}")
    public ResponseEntity<ApiResponse<TemplateWeek>> updateWeek(@PathVariable CurriculumTrack track, @PathVariable int weekNo,
                                                                @RequestBody UpdateTemplateWeekRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.updateWeek(track, weekNo, request), "Week saved"));
    }

    @PutMapping("/template/{track}/weeks/{weekNo}/days/{day}")
    public ResponseEntity<ApiResponse<TemplateWeek>> updateDay(@PathVariable CurriculumTrack track, @PathVariable int weekNo,
                                                               @PathVariable DayOfWeek day,
                                                               @RequestBody UpdateTemplateDayRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.updateDay(track, weekNo, day, request), "Day saved"));
    }

    @PutMapping("/template/{track}/weeks/{weekNo}/days/{day}/periods/{periodNo}")
    public ResponseEntity<ApiResponse<TemplateWeek>> savePeriod(@PathVariable CurriculumTrack track, @PathVariable int weekNo,
                                                                @PathVariable DayOfWeek day, @PathVariable int periodNo,
                                                                @RequestBody PeriodRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.savePeriod(track, weekNo, day, periodNo, request), "Period saved"));
    }

    @DeleteMapping("/template/{track}/weeks/{weekNo}/days/{day}/periods/{periodNo}")
    public ResponseEntity<ApiResponse<TemplateWeek>> deletePeriod(@PathVariable CurriculumTrack track, @PathVariable int weekNo,
                                                                  @PathVariable DayOfWeek day, @PathVariable int periodNo) {
        return ResponseEntity.ok(ApiResponse.success(service.deletePeriod(track, weekNo, day, periodNo), "Period deleted"));
    }

    @PostMapping("/template/reset")
    public ResponseEntity<ApiResponse<TemplateOverview>> reset() {
        return ResponseEntity.ok(ApiResponse.success(service.resetDraft(), "Draft changes discarded"));
    }

    @GetMapping("/releases")
    public ResponseEntity<ApiResponse<List<ReleaseView>>> releases() {
        return ResponseEntity.ok(ApiResponse.success(service.releases(), "Releases retrieved"));
    }

    @PostMapping("/releases")
    public ResponseEntity<ApiResponse<ReleaseView>> publish(@RequestBody PublishRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.publish(request), "Release published"));
    }

    @PostMapping("/releases/{version}/push")
    public ResponseEntity<ApiResponse<List<PushResult>>> push(@PathVariable int version, @RequestBody PushRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.push(version, request), "Release pushed"));
    }

    @GetMapping("/compliance")
    public ResponseEntity<ApiResponse<List<BranchCompliance>>> compliance() {
        return ResponseEntity.ok(ApiResponse.success(service.compliance(), "Branch curriculum status retrieved"));
    }
}

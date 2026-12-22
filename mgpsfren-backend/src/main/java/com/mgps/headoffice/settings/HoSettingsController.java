package com.mgps.headoffice.settings;

import com.mgps.common.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class HoSettingsController {

    private final HoSettingsService settings;

    public HoSettingsController(HoSettingsService settings) {
        this.settings = settings;
    }

    @GetMapping("/head-office/settings")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL')")
    public ResponseEntity<ApiResponse<?>> all() {
        return ResponseEntity.ok(ApiResponse.success(settings.all(), "Settings"));
    }

    @PutMapping("/head-office/settings")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> update(@RequestBody Map<String, String> changes) {
        return ResponseEntity.ok(ApiResponse.success(settings.update(changes), "Settings saved"));
    }

    /** Franchise name, support contacts and the colour branches inherit: for every signed-in user. */
    @GetMapping("/head-office/settings/public")
    public ResponseEntity<ApiResponse<?>> publicView() {
        return ResponseEntity.ok(ApiResponse.success(settings.publicView(), "Settings"));
    }
}

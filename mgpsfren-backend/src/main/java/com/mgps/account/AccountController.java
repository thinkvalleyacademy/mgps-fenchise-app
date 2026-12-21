package com.mgps.account;

import com.mgps.common.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** The signed-in user's own account. Every role has one. */
@RestController
@RequestMapping("/account")
@PreAuthorize("isAuthenticated()")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<?>> account() {
        return ResponseEntity.ok(ApiResponse.success(accounts.account(), "Account retrieved"));
    }

    @PutMapping("/profile")
    public ResponseEntity<ApiResponse<?>> profile(@RequestBody AccountService.ProfileUpdate update) {
        return ResponseEntity.ok(ApiResponse.success(accounts.updateProfile(update), "Your details are saved"));
    }

    @PutMapping("/preferences")
    public ResponseEntity<ApiResponse<?>> preferences(@RequestBody AccountService.PreferencesUpdate update) {
        return ResponseEntity.ok(ApiResponse.success(accounts.updatePreferences(update), "Preferences saved"));
    }
}

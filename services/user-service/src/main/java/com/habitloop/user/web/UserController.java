package com.habitloop.user.web;

import com.habitloop.user.service.UserService;
import com.habitloop.user.web.Dtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@Tag(name = "Users & Tenants", description = "Tenant-aware profile data")
public class UserController {
    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    @GetMapping("/api/users/me")
    @Operation(summary = "Current user's profile")
    public UserDto me() {
        return users.me();
    }

    @PutMapping("/api/users/me")
    @Operation(summary = "Update display name / timezone")
    public UserDto update(@Valid @RequestBody UpdateProfileRequest req) {
        return users.update(req);
    }

    @GetMapping("/api/users")
    @Operation(summary = "Members of the caller's tenant (community)")
    public List<UserDto> members() {
        return users.members();
    }

    @GetMapping("/api/users/{id}")
    @Operation(summary = "A member of the caller's tenant")
    public UserDto member(@PathVariable UUID id) {
        return users.member(id);
    }

    @GetMapping("/api/tenants/current")
    @Operation(summary = "Caller's tenant; join code is only visible to ADMINs")
    public TenantDto tenant() {
        return users.currentTenant();
    }
}

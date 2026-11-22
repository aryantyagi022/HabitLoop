package com.habitloop.user.service;

import com.habitloop.common.error.ApiException;
import com.habitloop.common.security.CurrentUser;
import com.habitloop.common.tenant.TenantContext;
import com.habitloop.user.domain.Role;
import com.habitloop.user.domain.User;
import com.habitloop.user.repo.TenantRepository;
import com.habitloop.user.repo.UserRepository;
import com.habitloop.user.web.Dtos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class UserService {
    private final UserRepository users;
    private final TenantRepository tenants;

    public UserService(UserRepository users, TenantRepository tenants) {
        this.users = users;
        this.tenants = tenants;
    }

    @Transactional(readOnly = true)
    public UserDto me() {
        return UserDto.of(current());
    }

    @Transactional
    public UserDto update(UpdateProfileRequest req) {
        User u = current();
        u.setDisplayName(req.displayName().trim());
        if (req.timezone() != null) u.setTimezone(AuthService.validTimezone(req.timezone()));
        return UserDto.of(u);
    }

    @Transactional(readOnly = true)
    public List<UserDto> members() {
        return users.findByTenantIdOrderByDisplayName(TenantContext.require()).stream().map(UserDto::of).toList();
    }

    @Transactional(readOnly = true)
    public UserDto member(UUID id) {
        return users.findByTenantIdAndId(TenantContext.require(), id).map(UserDto::of)
                .orElseThrow(() -> ApiException.notFound("User"));
    }

    @Transactional(readOnly = true)
    public TenantDto currentTenant() {
        UUID tenantId = TenantContext.require();
        var tenant = tenants.findById(tenantId).orElseThrow(() -> ApiException.notFound("Tenant"));
        long members = users.findByTenantIdOrderByDisplayName(tenantId).size();
        return TenantDto.of(tenant, members, Role.ADMIN.name().equals(CurrentUser.get().role()));
    }

    private User current() {
        return users.findByTenantIdAndId(TenantContext.require(), CurrentUser.get().userId())
                .orElseThrow(() -> ApiException.notFound("User"));
    }
}

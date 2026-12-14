package com.auction.system.web;

import com.auction.system.security.ClientIp;
import com.auction.system.security.CurrentUser;
import com.auction.system.service.UserService;
import com.auction.system.web.dto.Requests;
import com.auction.system.web.dto.Views;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class AuthController {
    private final UserService users;

    @PostMapping("/api/auth/register")
    public Views.AuthResponse register(@Valid @RequestBody Requests.Register r, HttpServletRequest req) {
        return users.register(r, ClientIp.of(req));
    }

    @PostMapping("/api/auth/login")
    public Views.AuthResponse login(@Valid @RequestBody Requests.Login r, HttpServletRequest req) {
        return users.login(r, ClientIp.of(req));
    }

    @GetMapping("/api/auth/me")
    public Views.Me me() { return users.me(CurrentUser.require().id()); }

    @PutMapping("/api/me/profile")
    public Views.Me update(@Valid @RequestBody Requests.UpdateProfile r) { return users.updateProfile(CurrentUser.require().id(), r); }

    @GetMapping("/api/users/{id}/profile")
    public Views.ProfileView profile(@PathVariable UUID id) { return users.profile(id); }
}

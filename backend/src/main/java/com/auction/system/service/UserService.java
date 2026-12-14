package com.auction.system.service;

import com.auction.system.common.ApiException;
import com.auction.system.config.AppProperties;
import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.Role;
import com.auction.system.domain.User;
import com.auction.system.domain.WalletTxType;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.RatingRepository;
import com.auction.system.repo.UserRepository;
import com.auction.system.security.BanCache;
import com.auction.system.security.JwtService;
import com.auction.system.web.dto.Requests;
import com.auction.system.web.dto.Views;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {
    private final UserRepository users;
    private final AuctionRepository auctions;
    private final RatingRepository ratings;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final WalletService wallet;
    private final ViewMapper views;
    private final AppProperties props;
    private final BanCache banCache;

    @Transactional
    public Views.AuthResponse register(Requests.Register r, String ip) {
        if (users.existsByUsernameIgnoreCase(r.username())) throw ApiException.conflict("USERNAME_TAKEN", "That username is taken");
        if (users.existsByEmailIgnoreCase(r.email())) throw ApiException.conflict("EMAIL_TAKEN", "An account with that email already exists");
        User u = createUser(r.username(), r.email(), r.password(), r.displayName(), Role.USER, ip);
        return new Views.AuthResponse(jwt.issue(u), me(u.getId()));
    }

    /** Also used by the seeder. */
    @Transactional
    public User createUser(String username, String email, String password, String displayName, Role role, String ip) {
        User u = new User();
        u.setUsername(username.trim());
        u.setEmail(email.trim().toLowerCase());
        u.setPasswordHash(encoder.encode(password));
        u.setDisplayName(displayName == null || displayName.isBlank() ? username : displayName.trim());
        u.setRole(role);
        u.setRegisterIp(ip);
        u.setBalance(BigDecimal.ZERO);
        users.save(u);
        BigDecimal credit = props.auction().welcomeCredit();
        if (credit != null && credit.signum() > 0) wallet.apply(u, WalletTxType.WELCOME, credit, "Welcome credit");
        return u;
    }

    @Transactional
    public Views.AuthResponse login(Requests.Login r, String ip) {
        String login = r.login().trim();
        User u = (login.contains("@") ? users.findByEmailIgnoreCase(login) : users.findByUsernameIgnoreCase(login))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Wrong username or password"));
        if (!encoder.matches(r.password(), u.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Wrong username or password");
        }
        if (u.isBanned()) throw ApiException.forbidden("This account has been suspended");
        u.setLastLoginIp(ip);
        users.save(u);
        return new Views.AuthResponse(jwt.issue(u), me(u.getId()));
    }

    public Views.Me me(UUID id) {
        User u = users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        BigDecimal held = wallet.held(id);
        return new Views.Me(u.getId(), u.getUsername(), u.getEmail(), u.getRole().name(), u.name(), u.getAvatarUrl(),
                u.getBio(), u.getLocation(), u.getBalance(), held, u.getBalance().subtract(held).max(BigDecimal.ZERO),
                u.getRatingAvg(), u.getRatingCount(), u.getCreatedAt());
    }

    @Transactional
    public Views.Me updateProfile(UUID id, Requests.UpdateProfile r) {
        User u = users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        if (r.displayName() != null && !r.displayName().isBlank()) u.setDisplayName(r.displayName().trim());
        if (r.bio() != null) u.setBio(r.bio().trim());
        if (r.location() != null) u.setLocation(r.location().trim());
        if (r.avatarUrl() != null) u.setAvatarUrl(FileStorageService.requireSafeImageUrl(r.avatarUrl()));
        users.save(u);
        return me(id);
    }

    public Views.ProfileView profile(UUID id) {
        User u = users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        var listings = auctions.findBySellerIdOrderByCreatedAtDesc(id, PageRequest.of(0, 24)).getContent().stream()
                .filter(a -> a.getStatus() == AuctionStatus.ACTIVE || a.getStatus() == AuctionStatus.SOLD).toList();
        long sold = auctions.findBySellerId(id).stream().filter(a -> a.getStatus() == AuctionStatus.SOLD).count();
        long active = listings.stream().filter(a -> a.getStatus() == AuctionStatus.ACTIVE).count();
        var rs = ratings.findByRateeIdOrderByCreatedAtDesc(id);
        var raters = views.usersById(rs.stream().map(r -> r.getRaterId()).toList());
        List<Views.RatingView> rv = rs.stream().limit(20).map(r -> new Views.RatingView(r.getId(),
                views.summary(raters.get(r.getRaterId())), r.getStars(), r.getComment(), r.getCreatedAt())).toList();
        return new Views.ProfileView(views.summary(u), u.getBio(), u.getLocation(), sold, active,
                views.auctions(listings, null), rv);
    }

    // ---- admin

    public Views.PageView<Views.AdminUserView> adminList(String q, int page) {
        PageRequest pr = PageRequest.of(Math.max(0, page), 25, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<User> p = (q == null || q.isBlank()) ? users.findAll(pr) : users.search(q.trim(), pr);
        return new Views.PageView<>(p.getContent().stream().map(this::adminView).toList(), p.getNumber(), p.getSize(),
                p.getTotalElements(), p.getTotalPages());
    }

    @Transactional
    public Views.AdminUserView setBanned(UUID id, boolean banned, UUID actingAdmin) {
        if (id.equals(actingAdmin)) throw ApiException.badRequest("SELF", "You can't ban yourself");
        User u = users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        u.setBanned(banned);
        users.save(u);
        banCache.evict(id);
        return adminView(u);
    }

    @Transactional
    public Views.AdminUserView setRole(UUID id, String role, UUID actingAdmin) {
        if (id.equals(actingAdmin)) throw ApiException.badRequest("SELF", "You can't change your own role");
        User u = users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        u.setRole(Role.valueOf(role));
        users.save(u);
        return adminView(u);
    }

    private Views.AdminUserView adminView(User u) {
        return new Views.AdminUserView(u.getId(), u.getUsername(), u.getEmail(), u.getRole().name(), u.isBanned(),
                u.getBalance(), u.getRatingAvg(), u.getRatingCount(), u.getRegisterIp(), u.getLastLoginIp(), u.getCreatedAt());
    }
}

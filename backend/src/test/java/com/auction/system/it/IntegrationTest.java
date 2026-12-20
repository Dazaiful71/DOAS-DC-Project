package com.auction.system.it;

import com.auction.system.cluster.ElectionService;
import com.auction.system.domain.Auction;
import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.Category;
import com.auction.system.domain.ItemCondition;
import com.auction.system.domain.Role;
import com.auction.system.domain.User;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.UserRepository;
import com.auction.system.security.AuthUser;
import com.auction.system.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.time.Instant;
import java.util.UUID;

/**
 * Boots the whole application as a single cluster node against real Postgres and Redis containers.
 * The containers start once per JVM and are shared by every integration test class, so the Spring
 * context can be cached between classes. Each test makes its own users and auctions, so tests never
 * see each other's data.
 */
@SpringBootTest
public abstract class IntegrationTest {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("auctiondb").withUsername("auctionuser").withPassword("auctionpass");

    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void wire(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.data.redis.host", REDIS::getHost);
        r.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        r.add("app.node.rmi-port", IntegrationTest::freePort);
        r.add("app.node.peers", () -> "");
        r.add("app.auction.seed-demo-data", () -> "false");
        // Tests close auctions themselves; keep the background closer out of the way.
        r.add("app.cluster.settlement-ms", () -> "3600000");
        r.add("app.ai.agent-interval-ms", () -> "3600000");
        r.add("app.uploads.dir", () -> System.getProperty("java.io.tmpdir") + "/doas-it-uploads");
    }

    private static int freePort() {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Autowired protected UserService userService;
    @Autowired protected UserRepository users;
    @Autowired protected AuctionRepository auctions;
    @Autowired protected ElectionService election;

    /** A single node elects itself a moment after startup; coordinator-only work needs that lease. */
    @BeforeEach
    void awaitLeadership() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 20_000;
        while (!election.isLeaderWithLease()) {
            if (System.currentTimeMillis() > deadline) throw new IllegalStateException("node never became leader");
            Thread.sleep(100);
        }
    }

    protected static BigDecimal rs(long v) { return BigDecimal.valueOf(v).setScale(2); }

    /** A fresh user with the standard welcome credit. */
    protected AuthUser newUser() {
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        User u = userService.createUser(name, name + "@test.local", "password-123", null, Role.USER, "127.0.0.1");
        return new AuthUser(u.getId(), u.getUsername(), Role.USER);
    }

    protected BigDecimal balance(AuthUser u) { return users.findById(u.id()).orElseThrow().getBalance(); }

    protected Auction newAuction(AuthUser seller, long startingPrice, Instant endTime) {
        return newAuction(seller, startingPrice, endTime, null, null);
    }

    protected Auction newAuction(AuthUser seller, long startingPrice, Instant endTime, BigDecimal reserve, BigDecimal increment) {
        Auction a = new Auction();
        a.setSellerId(seller.id());
        a.setTitle("Test lot " + UUID.randomUUID().toString().substring(0, 6));
        a.setDescription("Integration test item");
        a.setCategory(Category.ELECTRONICS);
        a.setCondition(ItemCondition.GOOD);
        a.setStartingPrice(rs(startingPrice));
        a.setCurrentPrice(rs(startingPrice));
        a.setReservePrice(reserve);
        a.setMinIncrement(increment);
        a.setStartTime(Instant.now().minusSeconds(60));
        a.setEndTime(endTime);
        a.setOriginalEndTime(endTime);
        a.setStatus(AuctionStatus.ACTIVE);
        return auctions.save(a);
    }

    protected Auction reload(Auction a) { return auctions.findById(a.getId()).orElseThrow(); }

    /** Moves an auction's deadline into the past so it can be closed. */
    protected void expire(Auction a) {
        Auction fresh = reload(a);
        fresh.setEndTime(Instant.now().minusSeconds(1));
        auctions.save(fresh);
    }
}

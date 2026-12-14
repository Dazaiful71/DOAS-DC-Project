package com.auction.system.service;

import com.auction.system.common.Money;
import com.auction.system.common.ApiException;
import com.auction.system.domain.User;
import com.auction.system.domain.WalletTransaction;
import com.auction.system.domain.WalletTxType;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.UserRepository;
import com.auction.system.repo.WalletTransactionRepository;
import com.auction.system.web.dto.Views;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Simulated wallet (no real payment rails). "Held" is the sum of the user's maximum bids on auctions
 * they currently lead: that money cannot be withdrawn or committed elsewhere until they are outbid.
 */
@Service
@RequiredArgsConstructor
public class WalletService {
    private static final BigDecimal MAX_BALANCE = new BigDecimal("10000000");

    private final UserRepository users;
    private final AuctionRepository auctions;
    private final WalletTransactionRepository txs;

    public BigDecimal held(UUID userId) { return auctions.exposure(userId); }

    /** Records a balance change. Caller must hold a row lock on the user. */
    public void apply(User u, WalletTxType type, BigDecimal signedAmount, String reference) {
        BigDecimal next = u.getBalance().add(signedAmount);
        if (next.signum() < 0) throw ApiException.badRequest("INSUFFICIENT_FUNDS", "Not enough funds in your wallet");
        u.setBalance(next);
        users.save(u);
        WalletTransaction t = new WalletTransaction();
        t.setUserId(u.getId());
        t.setType(type);
        t.setAmount(signedAmount);
        t.setBalanceAfter(next);
        t.setReference(reference);
        txs.save(t);
    }

    @Transactional
    public Views.WalletView deposit(UUID userId, BigDecimal amount) {
        User u = users.lockById(userId).orElseThrow(() -> ApiException.notFound("User"));
        if (u.getBalance().add(amount).compareTo(MAX_BALANCE) > 0) {
            throw ApiException.badRequest("LIMIT", "Demo wallets are capped at 1,00,00,000");
        }
        apply(u, WalletTxType.DEPOSIT, amount, "Demo top-up");
        return view(userId);
    }

    @Transactional
    public Views.WalletView withdraw(UUID userId, BigDecimal amount) {
        User u = users.lockById(userId).orElseThrow(() -> ApiException.notFound("User"));
        BigDecimal available = u.getBalance().subtract(held(userId));
        if (amount.compareTo(available) > 0) {
            throw ApiException.badRequest("INSUFFICIENT_FUNDS", "Only " + Money.inr(available)
                    + " is available. The rest backs bids you are currently winning.");
        }
        apply(u, WalletTxType.WITHDRAW, amount.negate(), "Withdrawal");
        return view(userId);
    }

    public Views.WalletView view(UUID userId) {
        User u = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        BigDecimal held = held(userId);
        return new Views.WalletView(u.getBalance(), held, u.getBalance().subtract(held).max(BigDecimal.ZERO),
                txs.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, 50)).stream()
                        .map(t -> new Views.WalletTxView(t.getId(), t.getType().name(), t.getAmount(), t.getBalanceAfter(),
                                t.getReference(), t.getCreatedAt())).toList());
    }
}

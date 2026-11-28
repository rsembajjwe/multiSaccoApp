package com.methaltech.sacco.subscription;

import com.methaltech.sacco.member.Member;
import com.methaltech.sacco.member.MemberRepository;
import com.methaltech.sacco.member.MemberSubscription;
import com.methaltech.sacco.member.MemberSubscriptionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ComplimentaryAccessService {

    private final SubscriptionRepository subscriptionRepository;
    private final MemberRepository memberRepository;
    private final MemberSubscriptionService memberSubscriptionService;

    ComplimentaryAccessService(
            SubscriptionRepository subscriptionRepository,
            MemberRepository memberRepository,
            MemberSubscriptionService memberSubscriptionService) {
        this.subscriptionRepository = subscriptionRepository;
        this.memberRepository = memberRepository;
        this.memberSubscriptionService = memberSubscriptionService;
    }

    @Transactional
    public Subscription grantSacco(String subscriptionId, int days) {
        Subscription subscription = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new IllegalArgumentException("Subscription not found."));
        subscription.grantComplimentaryAccess(days);
        return subscriptionRepository.save(subscription);
    }

    @Transactional
    public MemberGrant grantMember(String memberId, int days, String reason, String grantedBy) {
        Member member = memberRepository.findById(memberId)
                .filter(candidate -> "active".equals(candidate.getStatus()))
                .orElseThrow(() -> new IllegalArgumentException("Active member not found."));
        MemberSubscription subscription = memberSubscriptionService.ensureMandatorySubscription(member);
        subscription.grantComplimentaryAccess(days, reason, grantedBy);
        return new MemberGrant(member, subscription);
    }

    public record MemberGrant(Member member, MemberSubscription subscription) {
    }
}

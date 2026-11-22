package com.habitloop.challenge.service;

import com.habitloop.challenge.domain.*;
import com.habitloop.challenge.domain.Enums.*;
import com.habitloop.challenge.repo.*;
import com.habitloop.challenge.web.Dtos.*;
import com.habitloop.common.error.ApiException;
import com.habitloop.common.events.EventPublisher;
import com.habitloop.common.security.AuthUser;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Access rules (enforced here, never in the UI):
 * <ul>
 *   <li>Everything is scoped to the caller's tenant.</li>
 *   <li>PUBLIC challenges are visible to and joinable by anyone in the tenant.</li>
 *   <li>PRIVATE challenges are visible only to participants and to people holding a pending invite;
 *       to everyone else they do not exist (404, not 403, so ids cannot be probed).</li>
 * </ul>
 */
@Service
public class ChallengeService {
    private final ChallengeRepository challenges;
    private final ParticipantRepository participants;
    private final InviteRepository invites;
    private final FeedItemRepository feed;
    private final EventPublisher events;

    public ChallengeService(ChallengeRepository challenges, ParticipantRepository participants,
                            InviteRepository invites, FeedItemRepository feed, EventPublisher events) {
        this.challenges = challenges;
        this.participants = participants;
        this.invites = invites;
        this.feed = feed;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<ChallengeDto> list(AuthUser user, boolean joinedOnly) {
        var list = joinedOnly
                ? challenges.findJoined(user.tenantId(), user.userId())
                : challenges.findVisible(user.tenantId(), user.userId(), email(user));
        return list.stream().map(c -> toDto(user, c)).toList();
    }

    @Transactional(readOnly = true)
    public ChallengeDto get(AuthUser user, UUID id) {
        return toDto(user, visible(user, id));
    }

    @Transactional
    public ChallengeDto create(AuthUser user, ChallengeRequest req) {
        if (req.endDate().isBefore(req.startDate())) throw ApiException.badRequest("endDate must be on or after startDate");
        Challenge c = new Challenge(user.tenantId(), user.userId(), req.name().trim(), req.description(),
                req.category(), req.visibility(), req.startDate(), req.endDate(),
                req.targetPerWeek() == null ? 3 : req.targetPerWeek());
        challenges.save(c);
        participants.save(new Participant(c.getId(), user.userId(), user.tenantId(), user.displayName(),
                ParticipantRole.OWNER));
        feed.save(new FeedItem(c.getId(), user.tenantId(), user.userId(), user.displayName(), FeedType.CREATED,
                user.displayName() + " started the challenge"));
        publish("ChallengeCreated", c, user);
        publish("ChallengeJoined", c, user);
        return toDto(user, c);
    }

    @Transactional
    public ChallengeDto join(AuthUser user, UUID id) {
        Challenge c = visible(user, id);
        if (participants.findByChallengeIdAndUserId(id, user.userId()).isPresent()) return toDto(user, c);
        if (c.getVisibility() == Visibility.PRIVATE) {
            Invite invite = pendingInvite(user, c).orElseThrow(() -> ApiException.forbidden("Invite required"));
            invite.setStatus(InviteStatus.ACCEPTED);
        }
        addParticipant(user, c);
        return toDto(user, c);
    }

    @Transactional
    public void leave(AuthUser user, UUID id) {
        Challenge c = visible(user, id);
        Participant p = participants.findByChallengeIdAndUserId(id, user.userId())
                .orElseThrow(() -> ApiException.badRequest("You are not a participant"));
        if (p.getRole() == ParticipantRole.OWNER) throw ApiException.badRequest("The owner cannot leave the challenge");
        participants.delete(p);
        feed.save(new FeedItem(id, user.tenantId(), user.userId(), user.displayName(), FeedType.LEFT,
                user.displayName() + " left the challenge"));
        publish("ChallengeLeft", c, user);
    }

    @Transactional
    public InviteDto invite(AuthUser user, UUID id, InviteRequest req) {
        Challenge c = visible(user, id);
        participants.findByChallengeIdAndUserId(id, user.userId())
                .orElseThrow(() -> ApiException.forbidden("Only participants can invite"));
        String email = req.email().trim().toLowerCase();
        if (email.equals(email(user))) throw ApiException.badRequest("You cannot invite yourself");
        Invite invite = invites.findByChallengeIdAndEmail(id, email).orElse(null);
        if (invite == null) {
            invite = invites.save(new Invite(id, user.tenantId(), email, user.userId()));
            feed.save(new FeedItem(id, user.tenantId(), user.userId(), user.displayName(), FeedType.INVITED,
                    user.displayName() + " invited a new member"));
            events.publish("ChallengeInviteSent", user.tenantId(), Map.of("challengeId", id, "inviteId",
                    invite.getId(), "email", email, "invitedBy", user.userId()));
        } else if (invite.getStatus() == InviteStatus.DECLINED) {
            invite.setStatus(InviteStatus.PENDING);
        }
        return InviteDto.of(invite, c.getName());
    }

    @Transactional(readOnly = true)
    public List<InviteDto> myInvites(AuthUser user) {
        return invites.findByTenantIdAndEmailAndStatusOrderByCreatedAtDesc(user.tenantId(), email(user),
                        InviteStatus.PENDING).stream()
                .map(i -> InviteDto.of(i, challenges.findById(i.getChallengeId()).map(Challenge::getName).orElse("")))
                .toList();
    }

    @Transactional
    public ChallengeDto respond(AuthUser user, UUID inviteId, boolean accept) {
        Invite invite = invites.findByTenantIdAndId(user.tenantId(), inviteId)
                .filter(i -> i.getEmail().equals(email(user)))
                .orElseThrow(() -> ApiException.notFound("Invite not found"));
        if (invite.getStatus() != InviteStatus.PENDING) throw ApiException.conflict("Invite already " + invite.getStatus());
        Challenge c = challenges.findById(invite.getChallengeId()).orElseThrow();
        invite.setStatus(accept ? InviteStatus.ACCEPTED : InviteStatus.DECLINED);
        if (accept && participants.findByChallengeIdAndUserId(c.getId(), user.userId()).isEmpty()) {
            addParticipant(user, c);
        }
        return toDto(user, c);
    }

    @Transactional(readOnly = true)
    public List<ParticipantDto> participants(AuthUser user, UUID id) {
        visible(user, id);
        return participants.findByChallengeIdOrderByJoinedAt(id).stream().map(ParticipantDto::of).toList();
    }

    @Transactional(readOnly = true)
    public List<FeedItemDto> feed(AuthUser user, UUID id, int limit) {
        visible(user, id);
        int size = Math.max(1, Math.min(limit, 100));
        return feed.findByChallengeIdOrderByCreatedAtDesc(id, PageRequest.of(0, size)).stream()
                .map(FeedItemDto::of).toList();
    }

    private void addParticipant(AuthUser user, Challenge c) {
        participants.save(new Participant(c.getId(), user.userId(), user.tenantId(), user.displayName(),
                ParticipantRole.MEMBER));
        feed.save(new FeedItem(c.getId(), user.tenantId(), user.userId(), user.displayName(), FeedType.JOINED,
                user.displayName() + " joined the challenge"));
        publish("ChallengeJoined", c, user);
    }

    private Challenge visible(AuthUser user, UUID id) {
        Challenge c = challenges.findByTenantIdAndId(user.tenantId(), id)
                .orElseThrow(() -> ApiException.notFound("Challenge not found"));
        if (c.getVisibility() == Visibility.PUBLIC) return c;
        boolean member = participants.findByChallengeIdAndUserId(id, user.userId()).isPresent();
        if (member || pendingInvite(user, c).isPresent()) return c;
        throw ApiException.notFound("Challenge not found");
    }

    private Optional<Invite> pendingInvite(AuthUser user, Challenge c) {
        return invites.findByChallengeIdAndEmail(c.getId(), email(user))
                .filter(i -> i.getStatus() == InviteStatus.PENDING);
    }

    private ChallengeDto toDto(AuthUser user, Challenge c) {
        Participant me = participants.findByChallengeIdAndUserId(c.getId(), user.userId()).orElse(null);
        Invite invite = me == null ? pendingInvite(user, c).orElse(null) : null;
        return ChallengeDto.of(c, participants.countByChallengeId(c.getId()), me, invite);
    }

    private void publish(String type, Challenge c, AuthUser user) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("challengeId", c.getId());
        d.put("challengeName", c.getName());
        d.put("visibility", c.getVisibility().name());
        d.put("startDate", c.getStartDate().toString());
        d.put("endDate", c.getEndDate().toString());
        d.put("targetPerWeek", c.getTargetPerWeek());
        d.put("userId", user.userId());
        d.put("displayName", user.displayName());
        events.publish(type, c.getTenantId(), d);
    }

    private static String email(AuthUser user) {
        return user.email() == null ? "" : user.email().toLowerCase();
    }
}

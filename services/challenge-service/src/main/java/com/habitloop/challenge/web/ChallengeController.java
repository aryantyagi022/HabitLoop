package com.habitloop.challenge.web;

import com.habitloop.challenge.service.ChallengeService;
import com.habitloop.challenge.web.Dtos.*;
import com.habitloop.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/challenges")
@Tag(name = "Challenges", description = "Communities, invites, participation and the challenge feed")
public class ChallengeController {
    private final ChallengeService service;

    public ChallengeController(ChallengeService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Challenges visible to the caller (scope=joined for only the ones they participate in)")
    public List<ChallengeDto> list(@RequestParam(defaultValue = "all") String scope) {
        return service.list(CurrentUser.get(), "joined".equalsIgnoreCase(scope));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ChallengeDto create(@Valid @RequestBody ChallengeRequest req) {
        return service.create(CurrentUser.get(), req);
    }

    @GetMapping("/{id}")
    public ChallengeDto get(@PathVariable UUID id) { return service.get(CurrentUser.get(), id); }

    @PostMapping("/{id}/join")
    @Operation(summary = "Join a public challenge (or a private one you were invited to)")
    public ChallengeDto join(@PathVariable UUID id) { return service.join(CurrentUser.get(), id); }

    @PostMapping("/{id}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@PathVariable UUID id) { service.leave(CurrentUser.get(), id); }

    @PostMapping("/{id}/invites")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Invite someone (by email) from the same tenant")
    public InviteDto invite(@PathVariable UUID id, @Valid @RequestBody InviteRequest req) {
        return service.invite(CurrentUser.get(), id, req);
    }

    @GetMapping("/invites")
    @Operation(summary = "Pending invites addressed to the caller's email")
    public List<InviteDto> myInvites() { return service.myInvites(CurrentUser.get()); }

    @PostMapping("/invites/{inviteId}/accept")
    public ChallengeDto accept(@PathVariable UUID inviteId) {
        return service.respond(CurrentUser.get(), inviteId, true);
    }

    @PostMapping("/invites/{inviteId}/decline")
    public ChallengeDto decline(@PathVariable UUID inviteId) {
        return service.respond(CurrentUser.get(), inviteId, false);
    }

    @GetMapping("/{id}/participants")
    public List<ParticipantDto> participants(@PathVariable UUID id) {
        return service.participants(CurrentUser.get(), id);
    }

    @GetMapping("/{id}/feed")
    public List<FeedItemDto> feed(@PathVariable UUID id, @RequestParam(defaultValue = "30") int limit) {
        return service.feed(CurrentUser.get(), id, limit);
    }
}

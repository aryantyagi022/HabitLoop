package com.habitloop.challenge.domain;

public final class Enums {
    private Enums() {}

    public enum Visibility { PUBLIC, PRIVATE }

    public enum ParticipantRole { OWNER, MEMBER }

    public enum InviteStatus { PENDING, ACCEPTED, DECLINED }

    public enum FeedType { CREATED, JOINED, LEFT, INVITED, CHECK_IN }
}

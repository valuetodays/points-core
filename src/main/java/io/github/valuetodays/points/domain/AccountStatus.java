package io.github.valuetodays.points.domain;

public enum AccountStatus {
    ACTIVE, RESTRICTED, CLOSED;
    public AccountStatus next(AccountAction action) {
        return switch(action) {
            case RESTRICT -> {
                if (this!=ACTIVE) {
                    throw new DomainException("INVALID_ACCOUNT_TRANSITION");
                }
                yield RESTRICTED;
            }
            case RESTORE -> {
                if (this!=RESTRICTED) {
                    throw new DomainException("INVALID_ACCOUNT_TRANSITION");
                }
                yield ACTIVE;
            }
            case CLOSE -> {
                if (this==CLOSED) {
                    throw new DomainException("INVALID_ACCOUNT_TRANSITION");
                }
                yield CLOSED;
            }
        };
    }
    public void requireNewWork() {
        requireContinuation();
        if (this==RESTRICTED) {
            throw new DomainException("ACCOUNT_RESTRICTED");
        }
    }
    public void requireContinuation() {
        if (this==CLOSED) {
            throw new DomainException("ACCOUNT_CLOSED");
        }
    }
}

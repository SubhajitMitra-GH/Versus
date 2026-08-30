package com.versus.user.domain;

/** A player. The password hash never leaves the repository layer. */
public record Account(long id, String username, int rating, int duelsPlayed, int duelsWon) {

    public double winRate() {
        return duelsPlayed == 0 ? 0 : (double) duelsWon / duelsPlayed;
    }
}

package com.peerverse.model;

/**
 * Inheritance & Polymorphism:
 * Single Administrator oversees all members and moderates submissions;
 * only regular members create skill requests and add video meetings.
 */
public class Admin extends Member {
    public Admin(
            int id, String name, String email, String branch, String yearLabel,
            String bio, String skillsTeach, String skillsLearn,
            String linkedinUrl, String githubUrl, String portfolioUrl) {
        super(id, name, email, "admin", branch, yearLabel, bio,
                skillsTeach, skillsLearn, linkedinUrl, githubUrl, portfolioUrl, true);
    }

    @Override
    public String badge() {
        return "Administrator";
    }

    @Override
    public boolean canCreateRequestsAndMeetings() {
        return false;
    }

    @Override
    public boolean isAdmin() {
        return true;
    }
}

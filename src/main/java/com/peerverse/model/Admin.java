package com.peerverse.model;

// Admin account: views all members and moderates posts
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

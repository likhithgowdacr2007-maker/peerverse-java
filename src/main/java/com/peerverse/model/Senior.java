package com.peerverse.model;

/** Inheritance & Polymorphism: Senior peer mentor subclass. */
public class Senior extends Member {
    public Senior(
            int id, String name, String email, String branch, String yearLabel,
            String bio, String skillsTeach, String skillsLearn,
            String linkedinUrl, String githubUrl, String portfolioUrl, boolean verifiedMentor) {
        super(id, name, email, "senior", branch, yearLabel, bio,
                skillsTeach, skillsLearn, linkedinUrl, githubUrl, portfolioUrl, verifiedMentor);
    }

    @Override
    public String badge() {
        return "Senior Peer Mentor";
    }
}

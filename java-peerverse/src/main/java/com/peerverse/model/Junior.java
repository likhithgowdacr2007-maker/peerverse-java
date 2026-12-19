package com.peerverse.model;

/** Inheritance & Polymorphism: Junior student subclass. */
public class Junior extends Member {
    public Junior(
            int id, String name, String email, String branch, String yearLabel,
            String bio, String skillsTeach, String skillsLearn,
            String linkedinUrl, String githubUrl, String portfolioUrl, boolean verifiedMentor) {
        super(id, name, email, "junior", branch, yearLabel, bio,
                skillsTeach, skillsLearn, linkedinUrl, githubUrl, portfolioUrl, verifiedMentor);
    }

    @Override
    public String badge() {
        return "Junior Student";
    }
}

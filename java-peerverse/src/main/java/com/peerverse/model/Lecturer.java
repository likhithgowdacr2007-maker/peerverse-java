package com.peerverse.model;

/** Inheritance & Polymorphism: Lecturer / Faculty subclass. */
public class Lecturer extends Member {
    public Lecturer(
            int id, String name, String email, String branch, String yearLabel,
            String bio, String skillsTeach, String skillsLearn,
            String linkedinUrl, String githubUrl, String portfolioUrl, boolean verifiedMentor) {
        super(id, name, email, "lecturer", branch, yearLabel, bio,
                skillsTeach, skillsLearn, linkedinUrl, githubUrl, portfolioUrl, verifiedMentor);
    }

    @Override
    public String badge() {
        return "Lecturer / Faculty";
    }
}

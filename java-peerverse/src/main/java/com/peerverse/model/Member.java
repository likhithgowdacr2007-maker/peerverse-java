package com.peerverse.model;

/**
 * Abstraction & Encapsulation:
 * Abstract base class representing any PeerVerse participant.
 */
public abstract class Member {
    private int id;
    private String name;
    private String email;
    private String role;
    private String branch;
    private String yearLabel;
    private String bio;
    private String skillsTeach;
    private String skillsLearn;
    private String linkedinUrl;
    private String githubUrl;
    private String portfolioUrl;
    private boolean verifiedMentor;

    protected Member(
            int id,
            String name,
            String email,
            String role,
            String branch,
            String yearLabel,
            String bio,
            String skillsTeach,
            String skillsLearn,
            String linkedinUrl,
            String githubUrl,
            String portfolioUrl,
            boolean verifiedMentor) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.role = role;
        this.branch = branch;
        this.yearLabel = yearLabel;
        this.bio = bio;
        this.skillsTeach = skillsTeach;
        this.skillsLearn = skillsLearn;
        this.linkedinUrl = linkedinUrl;
        this.githubUrl = githubUrl;
        this.portfolioUrl = portfolioUrl;
        this.verifiedMentor = verifiedMentor;
    }

    /** Polymorphism: overridden by Junior, Senior, Lecturer, and Admin. */
    public abstract String badge();

    public boolean canCreateRequestsAndMeetings() {
        return true;
    }

    public boolean isAdmin() {
        return false;
    }

    public int getId() { return id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getRole() { return role; }
    public String getBranch() { return branch; }
    public String getYearLabel() { return yearLabel; }
    public String getBio() { return bio; }
    public String getSkillsTeach() { return skillsTeach; }
    public String getSkillsLearn() { return skillsLearn; }
    public String getLinkedinUrl() { return linkedinUrl; }
    public String getGithubUrl() { return githubUrl; }
    public String getPortfolioUrl() { return portfolioUrl; }
    public boolean isVerifiedMentor() { return verifiedMentor; }
}

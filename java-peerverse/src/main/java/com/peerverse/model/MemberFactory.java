package com.peerverse.model;

public final class MemberFactory {
    private MemberFactory() {}

    public static Member create(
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
        String r = role == null ? "junior" : role.trim().toLowerCase();
        return switch (r) {
            case "admin" -> new Admin(id, name, email, branch, yearLabel, bio,
                    skillsTeach, skillsLearn, linkedinUrl, githubUrl, portfolioUrl);
            case "lecturer" -> new Lecturer(id, name, email, branch, yearLabel, bio,
                    skillsTeach, skillsLearn, linkedinUrl, githubUrl, portfolioUrl, verifiedMentor);
            case "senior" -> new Senior(id, name, email, branch, yearLabel, bio,
                    skillsTeach, skillsLearn, linkedinUrl, githubUrl, portfolioUrl, verifiedMentor);
            default -> new Junior(id, name, email, branch, yearLabel, bio,
                    skillsTeach, skillsLearn, linkedinUrl, githubUrl, portfolioUrl, verifiedMentor);
        };
    }
}

package org.unipod.unipoderpbackend.service.submission;

import org.springframework.security.core.Authentication;

public final class SubmissionVisibility {
    private SubmissionVisibility() {
    }

    public static String scope(Authentication authentication) {
        if (has(authentication, "ADMINISTRATOR", "INNOVATION_COORDINATOR", "RECEPTIONIST",
                "OBSERVER")) {
            return "ALL";
        }
        boolean reviewer = has(authentication, "REVIEWER");
        boolean sectorOfficer = has(authentication, "SECTOR_OFFICER");
        boolean multimediaOfficer = has(authentication, "MULTIMEDIA_OFFICER");
        boolean telecomsOwner = has(authentication, "TELECOMS_DOMAIN_OWNER");
        boolean departmentReader = sectorOfficer || multimediaOfficer;
        if (reviewer && departmentReader) {
            return "REVIEWER_OR_SECTOR_OFFICER";
        }
        if (reviewer) {
            return "REVIEWER";
        }
        if (sectorOfficer) {
            return "SECTOR_OFFICER";
        }
        if (multimediaOfficer) {
            return "MULTIMEDIA_OFFICER";
        }
        if (telecomsOwner) {
            return "TELECOMS";
        }
        return "SUBMITTER";
    }

    private static boolean has(Authentication authentication, String... roles) {
        for (String role : roles) {
            if (authentication.getAuthorities().stream()
                    .anyMatch(authority -> authority.getAuthority().equals("ROLE_" + role))) {
                return true;
            }
        }
        return false;
    }
}

package org.unipod.unipoderpbackend.service.submitter;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.submitter.SubmitterSummary;
import org.unipod.unipoderpbackend.exception.training.InvalidTrainingException;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.auth.UserProfile;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;

/** Looks up enabled submitter accounts so staff can link them to training, mentorship and bookings. */
@Service
public class SubmitterDirectoryService {
    static final int MAX_RESULTS = 25;

    private final ApiUserRepository users;

    public SubmitterDirectoryService(ApiUserRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<SubmitterSummary> search(String query, Integer limit) {
        int size = limit == null ? 10 : Math.max(1, Math.min(limit, MAX_RESULTS));
        return users.searchSubmitters(normalise(query), PageRequest.of(0, size)).stream()
                .map(row -> {
                    ApiUser user = (ApiUser) row[0];
                    UserProfile profile = (UserProfile) row[1];
                    String fullName = user.getFullName() != null && !user.getFullName().isBlank()
                            ? user.getFullName()
                            : (profile == null ? null : profile.getFullName());
                    return new SubmitterSummary(
                            user.getId(),
                            user.getEmail(),
                            fullName,
                            profile == null ? null : profile.getAccountKind(),
                            profile == null ? null : profile.getStudentNumber(),
                            profile == null ? null : profile.getOrganisationName());
                })
                .toList();
    }

    /** Returns the enabled submitter account, or rejects the request when the id is not one. */
    @Transactional(readOnly = true)
    public ApiUser requireSubmitter(UUID userId) {
        ApiUser user = users.findById(userId)
                .orElseThrow(() -> new InvalidTrainingException("The selected submitter account was not found."));
        if (user.getRole() != ApiUserRole.SUBMITTER || !user.isEnabled()) {
            throw new InvalidTrainingException("The selected account is not an active submitter.");
        }
        return user;
    }

    /** The email of an enabled submitter account, used to address notifications. */
    @Transactional(readOnly = true)
    public java.util.Optional<String> findActiveEmail(UUID userId) {
        return users.findById(userId)
                .filter(user -> user.getRole() == ApiUserRole.SUBMITTER && user.isEnabled())
                .map(ApiUser::getEmail);
    }

    private static String normalise(String query) {
        if (query == null) {
            return "";
        }
        // % and _ are LIKE wildcards; staff typing them should search for the characters, not everything.
        return query.strip().toLowerCase(Locale.ROOT).replace("%", "").replace("_", "");
    }
}

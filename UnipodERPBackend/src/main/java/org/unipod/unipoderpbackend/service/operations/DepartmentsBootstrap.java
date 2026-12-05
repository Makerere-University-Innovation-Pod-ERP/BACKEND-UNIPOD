package org.unipod.unipoderpbackend.service.operations;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Sets the free-standing operations departments up on startup. A fresh database has the catalogue
 * but not these departments, and without the Multimedia sector and facility the multimedia training
 * and booking screens answer 409. Values come from configuration so a real notification address can
 * be supplied per environment without changing code.
 */
@Component
public class DepartmentsBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DepartmentsBootstrap.class);
    private static final String PLACEHOLDER_EMAIL = "multimedia@unipod.test";

    private final DepartmentSetupService departmentSetup;
    private final boolean enabled;
    private final String departmentName;
    private final String notificationEmail;
    private final String facilityName;
    private final String facilityLocation;
    private final int facilityCapacity;

    public DepartmentsBootstrap(
            DepartmentSetupService departmentSetup,
            @Value("${app.departments.bootstrap.enabled:true}") boolean enabled,
            @Value("${app.departments.multimedia.name:Multimedia}") String departmentName,
            @Value("${app.departments.multimedia.notification-email:" + PLACEHOLDER_EMAIL + "}") String notificationEmail,
            @Value("${app.departments.multimedia.facility-name:Multimedia Studio}") String facilityName,
            @Value("${app.departments.multimedia.facility-location:}") String facilityLocation,
            @Value("${app.departments.multimedia.facility-capacity:10}") int facilityCapacity) {
        this.departmentSetup = departmentSetup;
        this.enabled = enabled;
        this.departmentName = departmentName;
        this.notificationEmail = notificationEmail;
        this.facilityName = facilityName;
        this.facilityLocation = facilityLocation;
        this.facilityCapacity = facilityCapacity;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            log.info("Department bootstrap is disabled (app.departments.bootstrap.enabled=false).");
            return;
        }
        if (departmentName == null || departmentName.isBlank()
                || notificationEmail == null || notificationEmail.isBlank()) {
            log.error("Cannot set up the Multimedia department: app.departments.multimedia.name and "
                    + "app.departments.multimedia.notification-email must not be blank.");
            return;
        }
        if (facilityName != null && !facilityName.isBlank() && facilityCapacity < 1) {
            throw new IllegalStateException(
                    "app.departments.multimedia.facility-capacity must be at least 1.");
        }
        try {
            departmentSetup.ensureMultimediaDepartment(
                    departmentName, notificationEmail, facilityName, facilityLocation, facilityCapacity);
            if (isPlaceholder(notificationEmail)) {
                log.warn("The Multimedia department uses the placeholder notification address '{}'. "
                                + "Set MULTIMEDIA_NOTIFICATION_EMAIL (app.departments.multimedia.notification-email) "
                                + "to a real address before going live.",
                        notificationEmail);
            }
        } catch (RuntimeException exception) {
            log.error("Could not verify the Multimedia department at startup. "
                    + "Check app.departments.multimedia.* and database connectivity.", exception);
        }
    }

    private static boolean isPlaceholder(String email) {
        if (email == null || email.isBlank()) {
            return true;
        }
        String normalised = email.strip().toLowerCase(java.util.Locale.ROOT);
        return normalised.equals(PLACEHOLDER_EMAIL)
                || normalised.endsWith(".test")
                || normalised.endsWith(".invalid")
                || normalised.endsWith("@example.com");
    }
}

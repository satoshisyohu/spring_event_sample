package com.example.springeventsample.domain.notification;

import com.example.springeventsample.domain.applicationform.ApplicationFormUpdatedEvent;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

@Component
public class ApplicationFormNotificationPolicy implements NotificationPolicy<ApplicationFormUpdatedEvent> {

    @Override
    public Class<ApplicationFormUpdatedEvent> eventClass() {
        return ApplicationFormUpdatedEvent.class;
    }

    @Override
    public Optional<Notification> toNotification(@NotNull final ApplicationFormUpdatedEvent event) {
        var applicationForm = event.applicationForm();
        var notificationId = switch (applicationForm.status()) {
            case APPLIED -> NotificationId.APPLICATION_ACCEPTED;
            case REJECTED -> NotificationId.APPLICATION_REJECTED;
        };
        return Optional.of(new Notification(
                notificationId,
                String.valueOf(applicationForm.id()),
                // 仮の可変文言
                Map.of("appliedAt", applicationForm.appliedAt().toString()),
                applicationForm.updatedAt()));
    }
}

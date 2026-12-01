package com.example.springeventsample.notification;

import com.example.springeventsample.event.ApplicationFormUpdatedEvent;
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
    public Optional<Notification> toNotification(ApplicationFormUpdatedEvent event) {
        var applicationForm = event.applicationForm();
        var notificationId = switch (applicationForm.getStatus()) {
            case APPLIED -> NotificationId.APPLICATION_ACCEPTED;
            case REJECTED -> NotificationId.APPLICATION_REJECTED;
        };
        return Optional.of(new Notification(
                notificationId,
                String.valueOf(applicationForm.getId()),
                // 仮の可変文言
                Map.of("appliedAt", applicationForm.getAppliedAt().toString()),
                applicationForm.getUpdatedAt()));
    }
}

package com.campusflow;

import com.campusflow.domain.Event;
import com.campusflow.domain.EventStatus;
import com.campusflow.domain.RegistrationStatus;
import com.campusflow.domain.User;
import com.campusflow.domain.UserRole;
import com.campusflow.dto.AdminEventDetailResponse;
import com.campusflow.dto.AdminEventSummaryResponse;
import com.campusflow.dto.AdminRegistrationResponse;
import com.campusflow.dto.EventUpsertRequest;
import com.campusflow.dto.RegistrationResponse;
import com.campusflow.service.EventService;
import com.campusflow.service.RegistrationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class AdminEventLifecycleTest extends IntegrationTestBase {

    @Autowired
    private EventService eventService;

    @Autowired
    private RegistrationService registrationService;

    @Test
    void shouldPublishFinishAndCloseRegistrationActions() {
        User admin = createUser("admin", UserRole.ADMIN);
        User student = createUser("student1", UserRole.STUDENT);
        LocalDateTime now = LocalDateTime.now().withNano(0);

        EventUpsertRequest request = new EventUpsertRequest(
                "生命周期测试活动",
                "验证草稿、发布、结束和操作权限",
                "测试场地",
                "测试",
                "QA",
                now.plusDays(2).withHour(19),
                now.plusDays(2).withHour(21),
                now.minusHours(1),
                now.plusDays(1).withHour(23),
                1
        );

        AdminEventSummaryResponse created = eventService.create(request, admin.getId());
        assertThat(created.status()).isEqualTo(EventStatus.DRAFT);

        AdminEventDetailResponse detail = eventService.getAdminEventDetail(created.id());
        assertThat(detail.description()).isEqualTo(request.description());
        assertThat(detail.registrationStart()).isEqualTo(request.registrationStart());
        assertThat(detail.remainingSeats()).isEqualTo(1);

        eventService.publish(created.id());
        Event published = eventMapper.findById(created.id());
        assertThat(published.getStatus()).isEqualTo(EventStatus.PUBLISHED);

        RegistrationResponse registration = registrationService.register(created.id(), student.getId());
        assertThat(registration.status()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(registration.eventStatus()).isEqualTo(EventStatus.PUBLISHED);
        assertThat(registration.canCancel()).isTrue();
        assertThat(registration.canCheckIn()).isTrue();

        eventService.finish(created.id());

        RegistrationResponse finished = registrationService.findViewForUser(created.id(), student.getId());
        assertThat(finished.eventStatus()).isEqualTo(EventStatus.FINISHED);
        assertThat(finished.canCancel()).isFalse();
        assertThat(finished.canConfirm()).isFalse();
        assertThat(finished.canCheckIn()).isFalse();

        AdminRegistrationResponse adminRow = registrationService.adminRegistrations(created.id()).getFirst();
        assertThat(adminRow.canCheckIn()).isFalse();
    }

    @Test
    void shouldCancelActiveRegistrationsWhenEventIsCanceled() {
        User admin = createUser("admin", UserRole.ADMIN);
        User student = createUser("student1", UserRole.STUDENT);
        Event event = createEvent(admin.getId(), 5);
        registrationService.register(event.getId(), student.getId());

        eventService.cancel(event.getId());

        assertThat(eventMapper.findById(event.getId()).getStatus()).isEqualTo(EventStatus.CANCELED);
        assertThat(eventMapper.findById(event.getId()).getOccupiedCount()).isZero();
        assertThat(registrationService.findViewForUser(event.getId(), student.getId()).status())
                .isEqualTo(RegistrationStatus.CANCELED);
        assertThat(registrationService.findViewForUser(event.getId(), student.getId()).canCancel())
                .isFalse();
    }

    @Test
    void shouldAggregateAdminEventCountsAndComputeWaitlistPositionsInMemory() {
        User admin = createUser("admin", UserRole.ADMIN);
        User student1 = createUser("student1", UserRole.STUDENT);
        User student2 = createUser("student2", UserRole.STUDENT);
        User student3 = createUser("student3", UserRole.STUDENT);
        Event event1 = createEvent(admin.getId(), 1);
        Event event2 = createEvent(admin.getId(), 2);

        registrationService.register(event1.getId(), student1.getId());
        registrationService.register(event1.getId(), student2.getId());
        registrationService.register(event1.getId(), student3.getId());
        registrationService.register(event2.getId(), student1.getId());

        var summaries = eventService.listAdminEvents();
        AdminEventSummaryResponse summary1 = summaries.stream()
                .filter(item -> item.id().equals(event1.getId()))
                .findFirst()
                .orElseThrow();
        AdminEventSummaryResponse summary2 = summaries.stream()
                .filter(item -> item.id().equals(event2.getId()))
                .findFirst()
                .orElseThrow();

        assertThat(summary1.confirmedCount()).isEqualTo(1);
        assertThat(summary1.waitlistedCount()).isEqualTo(2);
        assertThat(summary2.confirmedCount()).isEqualTo(1);
        assertThat(summary2.waitlistedCount()).isZero();

        var adminRows = registrationService.adminRegistrations(event1.getId());
        var waitlistedPositions = adminRows.stream()
                .filter(row -> row.status() == RegistrationStatus.WAITLISTED)
                .map(AdminRegistrationResponse::waitlistPosition)
                .toList();
        assertThat(waitlistedPositions).containsExactly(1, 2);
    }
}

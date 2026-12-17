package com.mgps.communication.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.communication.dto.CommunicationDtos.AnnouncementRequest;
import com.mgps.communication.entity.Announcement;
import com.mgps.communication.repository.AnnouncementRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnnouncementServiceTest {

    @Mock private AnnouncementRepository announcementRepository;
    @Mock private AppUserRepository appUserRepository;
    @Mock private NotificationService notificationService;
    @Mock private TenantGuard tenantGuard;

    @InjectMocks
    private AnnouncementService service;

    private final UUID schoolId = UUID.randomUUID();
    private final UUID adminId = UUID.randomUUID();

    @Test
    void roleTargetedAnnouncementNotifiesThatRoleExceptTheAuthor() {
        AppUser parentA = user(UUID.randomUUID());
        AppUser parentB = user(UUID.randomUUID());
        AppUser author = user(adminId);
        when(announcementRepository.save(any(Announcement.class))).thenAnswer(inv -> inv.getArgument(0));
        when(appUserRepository.findBySchoolIdAndRole(schoolId, UserRole.PARENT)).thenReturn(List.of(parentA, parentB, author));

        AnnouncementRequest request = request("Annual day", "Annual day is on Friday at 10 AM.");
        request.setAudienceRole(UserRole.PARENT);
        service.createAnnouncement(request, adminId);

        ArgumentCaptor<NotificationMessage> sent = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(notificationService, times(2)).notify(sent.capture());
        assertThat(sent.getAllValues()).extracting(NotificationMessage::recipientUserId)
            .containsExactlyInAnyOrder(parentA.getId(), parentB.getId());
        verify(tenantGuard).assertSchoolAccessible(schoolId);
    }

    @Test
    void listHidesExpiredAnnouncements() {
        Announcement live = new Announcement(UUID.randomUUID(), schoolId, "Live", "b", null, null, adminId, null);
        Announcement expired = new Announcement(UUID.randomUUID(), schoolId, "Old", "b", null, null, adminId,
            LocalDateTime.now().minusDays(1));
        when(announcementRepository.findBySchoolIdOrderByCreatedAtDesc(schoolId)).thenReturn(List.of(live, expired));

        assertThat(service.getAnnouncements(schoolId)).extracting(a -> a.getTitle()).containsExactly("Live");
    }

    @Test
    void parentSeesOnlyAnnouncementsAddressedToParentsAndTheirChildsClass() {
        UUID nursery = UUID.randomUUID();
        UUID lkg = UUID.randomUUID();
        com.mgps.access.AccessScopeService scope = org.mockito.Mockito.mock(com.mgps.access.AccessScopeService.class);
        when(scope.currentScope()).thenReturn(new com.mgps.access.AccessScopeService.Scope(
            false, UserRole.PARENT, java.util.Set.of(UserRole.PARENT), java.util.Set.of(nursery), java.util.Set.of(UUID.randomUUID())));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "accessScope", scope);

        Announcement everyone = new Announcement(UUID.randomUUID(), schoolId, "Holiday", "b", null, null, adminId, null);
        Announcement teachersOnly = new Announcement(UUID.randomUUID(), schoolId, "Staff meeting", "b", UserRole.TEACHER, null, adminId, null);
        Announcement nurseryParents = new Announcement(UUID.randomUUID(), schoolId, "Nursery picnic", "b", UserRole.PARENT, nursery, adminId, null);
        Announcement lkgParents = new Announcement(UUID.randomUUID(), schoolId, "LKG picnic", "b", UserRole.PARENT, lkg, adminId, null);
        when(announcementRepository.findBySchoolIdOrderByCreatedAtDesc(schoolId))
            .thenReturn(List.of(everyone, teachersOnly, nurseryParents, lkgParents));

        assertThat(service.getAnnouncements(schoolId)).extracting(a -> a.getTitle())
            .containsExactly("Holiday", "Nursery picnic");
    }

    @Test
    void requiresTitleAndBody() {
        assertThatThrownBy(() -> service.createAnnouncement(request(null, "body"), adminId))
            .isInstanceOf(BusinessLogicException.class);
        verify(announcementRepository, never()).save(any());
    }

    private AnnouncementRequest request(String title, String body) {
        AnnouncementRequest request = new AnnouncementRequest();
        request.setSchoolId(schoolId);
        request.setTitle(title);
        request.setBody(body);
        return request;
    }

    private AppUser user(UUID id) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setSchoolId(schoolId);
        user.setRole(UserRole.PARENT);
        return user;
    }
}

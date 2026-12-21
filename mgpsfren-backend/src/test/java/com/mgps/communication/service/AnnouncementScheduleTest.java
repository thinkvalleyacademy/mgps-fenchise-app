package com.mgps.communication.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.communication.dto.CommunicationDtos.AnnouncementRequest;
import com.mgps.communication.dto.CommunicationDtos.Attachment;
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
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnnouncementScheduleTest {

    @Mock private AnnouncementRepository announcementRepository;
    @Mock private AppUserRepository appUserRepository;
    @Mock private NotificationService notificationService;
    @Mock private TenantGuard tenantGuard;

    @InjectMocks
    private AnnouncementService service;

    private final UUID schoolId = UUID.randomUUID();
    private final UUID adminId = UUID.randomUUID();

    private AnnouncementRequest request() {
        AnnouncementRequest r = new AnnouncementRequest();
        r.setSchoolId(schoolId);
        r.setTitle("Holiday");
        r.setBody("School is closed on Monday.");
        r.setTitleHi("अवकाश");
        r.setBodyHi("सोमवार को विद्यालय बंद रहेगा।");
        return r;
    }

    @Test
    void scheduledNoticeIsNotSentUntilItsTime() {
        when(announcementRepository.save(any(Announcement.class))).thenAnswer(inv -> inv.getArgument(0));
        AnnouncementRequest r = request();
        r.setPublishAt(LocalDateTime.now().plusHours(3));
        var created = service.createAnnouncement(r, adminId);
        assertThat(created.isPublished()).isFalse();
        verifyNoInteractions(notificationService);

        Announcement due = new Announcement(created.getAnnouncementId(), schoolId, "Holiday", "b", null, null, adminId, null);
        due.setPublished(false);
        due.setPublishAt(LocalDateTime.now().minusMinutes(1));
        AppUser parent = new AppUser();
        parent.setId(UUID.randomUUID());
        when(announcementRepository.findByPublishedFalseAndPublishAtLessThanEqual(any())).thenReturn(List.of(due));
        when(appUserRepository.findBySchoolId(schoolId)).thenReturn(List.of(parent));

        assertThat(service.publishDue(LocalDateTime.now())).isEqualTo(1);
        assertThat(due.isPublished()).isTrue();
        ArgumentCaptor<NotificationMessage> sent = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(notificationService).notify(sent.capture());
        assertThat(sent.getValue().announcementId()).isEqualTo(due.getId());
        assertThat(sent.getValue().link()).isEqualTo("/communication/board");
    }

    @Test
    void endBeforeSendIsRefused() {
        AnnouncementRequest r = request();
        r.setPublishAt(LocalDateTime.now().plusDays(2));
        r.setExpiresAt(LocalDateTime.now().plusDays(1));
        assertThatThrownBy(() -> service.createAnnouncement(r, adminId)).isInstanceOf(BusinessLogicException.class);
    }

    @Test
    void onlyImagesAndPdfsAttach() {
        AnnouncementRequest r = request();
        r.setAttachment(new Attachment("run.exe", "data:application/x-msdownload;base64,AAAA"));
        assertThatThrownBy(() -> service.createAnnouncement(r, adminId)).hasMessageContaining("PDF");
    }

    @Test
    void hindiVersionIsUsedWhenChosen() {
        Announcement a = new Announcement(UUID.randomUUID(), schoolId, "Holiday", "Closed", UserRole.PARENT, null, adminId, null);
        a.setTitleHi("अवकाश");
        assertThat(a.titleFor("hi")).isEqualTo("अवकाश");
        assertThat(a.bodyFor("hi")).as("no Hindi body: English").isEqualTo("Closed");
        assertThat(a.titleFor("en")).isEqualTo("Holiday");
    }

    @Test
    void attachmentNamesAreCleaned() {
        assertThat(AnnouncementService.cleanName("../../etc/pass\nwd.pdf")).doesNotContain("/").doesNotContain("\n");
        assertThat(AnnouncementService.cleanName(null)).isEqualTo("attachment");
    }
}

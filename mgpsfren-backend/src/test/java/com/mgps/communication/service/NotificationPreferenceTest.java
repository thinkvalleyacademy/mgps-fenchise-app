package com.mgps.communication.service;

import com.mgps.account.AccountService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class NotificationPreferenceTest {

    @Test
    @SuppressWarnings("unchecked")
    void mutedCategoriesAreNotDeliveredButNoticesAre() {
        UUID parent = UUID.randomUUID();
        List<NotificationMessage> sent = new ArrayList<>();
        NotificationChannel channel = sent::add;
        NotificationService service = new NotificationService(null, List.of(channel));
        AccountService accounts = mock(AccountService.class);
        when(accounts.isMuted(parent, "FEES")).thenReturn(true);
        ObjectProvider<AccountService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(accounts);
        ReflectionTestUtils.setField(service, "accounts", provider);

        service.notify(new NotificationMessage(null, parent, "Fee due", "...", "FEES"));
        service.notify(new NotificationMessage(null, parent, "Absent today", "...", "ATTENDANCE"));
        service.notify(new NotificationMessage(null, parent, "Sports day", "...", null));

        assertThat(sent).extracting(NotificationMessage::title).containsExactly("Absent today", "Sports day");
    }
}

package com.mgps.student.contacts;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.student.contacts.ContactDtos.Contacts;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContactChangeRulesTest {

    @Test
    void cleansPhonesRelationsAndPickupLines() {
        Contacts c = ContactChangeService.clean(new Contacts(" Ravi Kumar ", "+91 98765 43210", "uncle",
            null, "", null, "  Sita (Grandmother) 9876500000 \n\n  Driver Mohan  "));
        assertThat(c.emergencyName()).isEqualTo("Ravi Kumar");
        assertThat(c.emergencyPhone()).isEqualTo("9876543210");
        assertThat(c.emergencyRelation()).isEqualTo("Uncle");
        assertThat(c.guardian2Name()).isNull();
        assertThat(c.guardian2Phone()).isNull();
        assertThat(c.pickupPeople()).isEqualTo("Sita (Grandmother) 9876500000\nDriver Mohan");
    }

    @Test
    void emergencyContactIsRequired() {
        assertThatThrownBy(() -> ContactChangeService.clean(new Contacts("Ravi", null, null, null, null, null, null)))
            .isInstanceOf(BusinessLogicException.class).hasMessageContaining("emergency contact");
    }

    @Test
    void guardianNeedsNameAndPhoneTogether() {
        assertThatThrownBy(() -> ContactChangeService.clean(new Contacts("Ravi", "9876543210", null, "Asha", null, null, null)))
            .isInstanceOf(BusinessLogicException.class).hasMessageContaining("both");
    }

    @Test
    void rejectsBadPhonesUnknownRelationsAndLongPickupLists() {
        assertThatThrownBy(() -> ContactChangeService.clean(new Contacts("Ravi", "12345", null, null, null, null, null)))
            .hasMessageContaining("10 digits");
        assertThatThrownBy(() -> ContactChangeService.clean(new Contacts("Ravi", "9876543210", "Boss", null, null, null, null)))
            .hasMessageContaining("Relation should be");
        assertThatThrownBy(() -> ContactChangeService.clean(new Contacts("Ravi", "9876543210", null, null, null, null,
            "a\nb\nc\nd\ne\nf\ng"))).hasMessageContaining("at most 6");
    }
}

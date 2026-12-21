package com.mgps.account;

import com.mgps.common.exception.BusinessLogicException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountPhoneTest {
    @Test
    void normalisesIndianNumbers() {
        assertThat(AccountService.normalisePhone("+91 98765-43210")).isEqualTo("9876543210");
        assertThat(AccountService.normalisePhone("09876543210")).isEqualTo("9876543210");
        assertThat(AccountService.normalisePhone("  ")).isNull();
        assertThatThrownBy(() -> AccountService.normalisePhone("12345")).isInstanceOf(BusinessLogicException.class);
    }
}

package com.eventticketing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

// CI 실패 화면을 보여주기 위한 임시 데모 테스트. 데모 후 삭제한다.
class CiFailureDemoTest {

    @DisplayName("의도적으로 실패하는 테스트 (CI 데모용)")
    @Test
    void intentionalFailure_forCiDemo() {
        assertThat(1 + 1).isEqualTo(3);
    }
}

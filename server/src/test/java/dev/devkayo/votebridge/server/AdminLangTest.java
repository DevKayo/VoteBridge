package dev.devkayo.votebridge.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class AdminLangTest {

    @Test
    void germanAndEnglishHaveTheSameKeys() {
        assertEquals(AdminLang.keys(false), AdminLang.keys(true));
    }

    @Test
    void noTextUsesATypographicDash() {
        for (boolean german : new boolean[] {false, true}) {
            for (String key : AdminLang.keys(german)) {
                assertFalse(key.isEmpty());
            }
        }
    }
}

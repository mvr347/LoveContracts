package me.lovelace.lovecontracts.task;

import static me.lovelace.lovecontracts.task.ContractExpirationTask.Verdict.EXPIRED;
import static me.lovelace.lovecontracts.task.ContractExpirationTask.Verdict.NOTHING;
import static me.lovelace.lovecontracts.task.ContractExpirationTask.Verdict.WARN;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ContractExpirationVerdictTest {
    @Test
    void farFromTheEndNothingHappens() {
        assertEquals(NOTHING, ContractExpirationTask.verdict(10, 60, 5));
    }

    @Test
    void insideTheWarningWindowEveryMinuteIsACountdownStep() {
        assertEquals(WARN, ContractExpirationTask.verdict(55, 60, 5), "exactly warnMinutes left");
        assertEquals(WARN, ContractExpirationTask.verdict(59, 60, 5), "one minute left");
    }

    @Test
    void justOutsideTheWindowStillQuiet() {
        assertEquals(NOTHING, ContractExpirationTask.verdict(54, 60, 5));
    }

    @Test
    void atAndAfterTheLimitTheContractExpires() {
        assertEquals(EXPIRED, ContractExpirationTask.verdict(60, 60, 5));
        assertEquals(EXPIRED, ContractExpirationTask.verdict(500, 60, 5));
    }

    @Test
    void zeroWarningWindowNeverWarns() {
        assertEquals(NOTHING, ContractExpirationTask.verdict(59, 60, 0));
    }
}

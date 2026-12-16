package ru.cus.server;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static ru.cus.server.RegistryService.*;

class RegistryServiceTest {
    private static final LocalDate DATE = LocalDate.of(2026,12,20);
    private AthleteInput input(LocalDate birth, BigDecimal weight, MedicalStatus medical, AthleteStatus status) {
        return new AthleteInput(" Test "," Athlete ","  ",birth,Sex.MALE,TechnicalRank.BEGINNER,null,
                weight,null,UUID.randomUUID(),null,medical,status);
    }
    @Test void defaultsAndNormalization() {
        var a = RegistryService.validateAthlete(input(DATE.minusYears(8),new BigDecimal("28.125"),null,null),DATE,true);
        assertEquals("Test",a.lastName()); assertNull(a.middleName());
        assertEquals(MedicalStatus.UNKNOWN,a.medicalStatus()); assertEquals(AthleteStatus.ACTIVE,a.status());
        assertEquals(new BigDecimal("28.125"),a.declaredWeight());
        assertEquals(TechnicalRank.BEGINNER,a.technicalRank());
    }
    @Test void rejectsFutureBirthDate() {
        assertThrows(ApiException.class,()->RegistryService.validateAthlete(input(DATE.plusDays(1),null,null,null),DATE,true));
    }
    @Test void validatesWeightWithoutRounding() {
        assertNull(RegistryService.weight(null));
        assertEquals(new BigDecimal("28.500"),RegistryService.weight(new BigDecimal("28.5000")));
        for (String invalid : new String[]{"0","-1","0.0001","28.1234","1000"})
            assertThrows(ApiException.class,()->RegistryService.weight(new BigDecimal(invalid)));
    }
    @Test void updateRequiresExplicitStatuses() {
        assertThrows(ApiException.class,()->RegistryService.validateAthlete(input(DATE.minusYears(8),null,null,null),DATE,false));
        var a = RegistryService.validateAthlete(input(DATE.minusYears(8),null,MedicalStatus.ADMITTED,AthleteStatus.WITHDRAWN),DATE,false);
        assertEquals(AthleteStatus.WITHDRAWN,a.status()); assertNull(a.declaredWeight());
    }
}

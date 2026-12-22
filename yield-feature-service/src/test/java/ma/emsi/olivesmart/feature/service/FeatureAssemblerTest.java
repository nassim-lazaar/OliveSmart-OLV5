package ma.emsi.olivesmart.feature.service;

import ma.emsi.olivesmart.common.exception.BusinessRuleException;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.feature.client.ExternalDataClient;
import ma.emsi.olivesmart.feature.client.FarmClient;
import ma.emsi.olivesmart.feature.client.HarvestClient;
import ma.emsi.olivesmart.feature.dto.FeatureSetRequest;
import ma.emsi.olivesmart.feature.messaging.FeaturePublisher;
import ma.emsi.olivesmart.feature.repository.FeatureSetRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class FeatureAssemblerTest {

    @Mock private FeatureSetRepository featureSetRepository;
    @Mock private FarmClient farmClient;
    @Mock private HarvestClient harvestClient;
    @Mock private ExternalDataClient externalDataClient;
    @Mock private FeaturePublisher featurePublisher;
    @Mock private ParcelGuard parcelGuard;

    @Test
    void shouldRejectForecastDateAfterCampaignHarvestToPreventTemporalLeakage() {
        FeatureAssembler assembler = new FeatureAssembler(
                featureSetRepository, farmClient, harvestClient, externalDataClient,
                featurePublisher, parcelGuard, "olv5-morocco-realclimate-sim-v2.0"
        );

        FeatureSetRequest leakyRequest = new FeatureSetRequest(
                UUID.randomUUID(),
                2026,
                LocalDate.of(2026, 12, 10)
        );

        BusinessRuleException ex = assertThrows(BusinessRuleException.class, () -> assembler.assembleFeatureSet(leakyRequest));
        assertTrue(ex.getMessage().toLowerCase().contains("leakage"));
        verifyNoInteractions(farmClient, externalDataClient);
    }
}

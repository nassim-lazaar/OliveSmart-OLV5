package ma.emsi.olivesmart.forecast.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import ma.emsi.olivesmart.common.events.ForecastCompletedEvent;
import ma.emsi.olivesmart.common.events.ForecastRequestedEvent;
import ma.emsi.olivesmart.common.exception.BusinessRuleException;
import ma.emsi.olivesmart.common.exception.ResourceNotFoundException;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.forecast.client.FeatureClient;
import ma.emsi.olivesmart.forecast.domain.*;
import ma.emsi.olivesmart.forecast.dto.ForecastRequestDto;
import ma.emsi.olivesmart.forecast.dto.ForecastResponse;
import ma.emsi.olivesmart.forecast.dto.ForecastStatusDto;
import ma.emsi.olivesmart.forecast.messaging.ForecastMessaging;
import ma.emsi.olivesmart.forecast.repository.ForecastRepository;
import ma.emsi.olivesmart.forecast.repository.ForecastRequestRepository;
import ma.emsi.olivesmart.forecast.repository.ProcessedForecastEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class ForecastOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(ForecastOrchestrator.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, String>> PROVENANCE_MAP_TYPE = new TypeReference<>() {};

    private final ForecastRequestRepository requestRepository;
    private final ForecastRepository forecastRepository;
    private final ProcessedForecastEventRepository processedEventRepository;
    private final FeatureClient featureClient;
    private final ForecastMessaging messaging;
    private final ParcelGuard parcelGuard;
    private final String defaultModelVersion;
    private final String disclaimer;

    public ForecastOrchestrator(
            ForecastRequestRepository requestRepository,
            ForecastRepository forecastRepository,
            ProcessedForecastEventRepository processedEventRepository,
            FeatureClient featureClient,
            ForecastMessaging messaging,
            ParcelGuard parcelGuard,
            @Value("${olivesmart.forecast.default-model-version:catboost-v2}") String defaultModelVersion,
            @Value("${olivesmart.forecast.disclaimer:Prévision statistique avec intervalle — sans garantie de rendement.}") String disclaimer
    ) {
        this.requestRepository = requestRepository;
        this.forecastRepository = forecastRepository;
        this.processedEventRepository = processedEventRepository;
        this.featureClient = featureClient;
        this.messaging = messaging;
        this.parcelGuard = parcelGuard;
        this.defaultModelVersion = defaultModelVersion;
        this.disclaimer = disclaimer;
    }

    @Transactional
    public ForecastStatusDto submitForecast(ForecastRequestDto dto) {
        parcelGuard.assertCanAccessParcel(dto.parcelId());

        FeatureClient.FeatureSetDto featureSet;
        try {
            featureSet = featureClient.assembleFeatureSet(
                    new FeatureClient.FeatureSetBuildRequest(dto.parcelId(), dto.campaign(), dto.forecastDate())
            );
        } catch (FeignException.NotFound ex) {
            throw new ResourceNotFoundException("Parcel or feature data not found for parcel " + dto.parcelId());
        } catch (FeignException.BadRequest ex) {
            throw new BusinessRuleException("Feature assembly rejected (possible temporal leakage): " + ex.contentUTF8(), 400);
        }

        String modelVersion = (dto.modelVersion() != null && !dto.modelVersion().isBlank())
                ? dto.modelVersion()
                : defaultModelVersion;

        ForecastRequest newReq = new ForecastRequest(
                null,
                dto.parcelId(),
                dto.campaign(),
                dto.forecastDate(),
                featureSet.id(),
                featureSet.datasetVersion(),
                modelVersion,
                parcelGuard.getCurrentUsername()
        );
        if (featureSet.sourceProvenance() != null && !featureSet.sourceProvenance().isEmpty()) {
            try {
                newReq.setSourceProvenanceJson(OBJECT_MAPPER.writeValueAsString(featureSet.sourceProvenance()));
            } catch (Exception ex) {
                log.debug("Could not serialize source provenance: {}", ex.getMessage());
            }
        }
        ForecastRequest savedReq = requestRepository.save(newReq);

        Double areaHa = featureSet.areaHa() != null
                ? featureSet.areaHa()
                : (featureSet.featureVector() != null ? featureSet.featureVector().get("area_ha") : null);

        String jobId = "fcst-" + savedReq.getId();
        ForecastRequestedEvent event = new ForecastRequestedEvent(
                jobId,
                "OLV-5",
                savedReq.getId(),
                savedReq.getParcelId(),
                savedReq.getCampaign(),
                savedReq.getForecastDate(),
                featureSet.id(),
                featureSet.datasetVersion(),
                List.of("feature-set://" + featureSet.id()),
                featureSet.featureVector(),
                modelVersion,
                savedReq.getRequestedBy(),
                MDC.get("traceId"),
                Instant.now(),
                areaHa,
                featureSet.region()
        );
        messaging.publishForecastRequested(event);

        return new ForecastStatusDto(
                savedReq.getId(),
                jobId,
                savedReq.getParcelId(),
                savedReq.getCampaign(),
                savedReq.getForecastDate(),
                savedReq.getFeatureSetId(),
                savedReq.getDatasetVersion(),
                savedReq.getModelVersion(),
                savedReq.getStatus(),
                savedReq.getCreatedAt()
        );
    }

    @Transactional
    public void handleForecastCompleted(ForecastCompletedEvent event) {
        String dedupKey = "forecast.completed:" + event.jobId();
        if (processedEventRepository.existsById(dedupKey)) {
            log.info("Skipping duplicate forecast.completed event {}", dedupKey);
            return;
        }

        ForecastRequest req = requestRepository.findById(event.requestId()).orElse(null);
        if (req == null) {
            log.warn("Received forecast.completed for unknown requestId={}", event.requestId());
            return;
        }
        processedEventRepository.save(new ProcessedForecastEvent(dedupKey));

        if ("FAILED".equalsIgnoreCase(event.status())) {
            req.setStatus(RequestStatus.FAILED);
            req.setErrorCode(event.errorCode());
            requestRepository.save(req);
            return;
        }

        req.setStatus(RequestStatus.COMPLETED);
        if (event.modelVersion() != null && !event.modelVersion().isBlank()) {
            req.setModelVersion(event.modelVersion());
        }
        requestRepository.save(req);

        Forecast forecast = new Forecast(
                null,
                req,
                event.estimateKgHa() != null ? event.estimateKgHa() : 0.0,
                event.lowerKgHa() != null ? event.lowerKgHa() : 0.0,
                event.upperKgHa() != null ? event.upperKgHa() : 0.0,
                event.confidence() != null ? event.confidence() : 0.90,
                event.resultUri(),
                event.durationMs(),
                disclaimer
        );
        if (event.explanations() != null) {
            for (ForecastCompletedEvent.ExplanationItem item : event.explanations()) {
                forecast.addExplanation(item.featureName(), item.shapValue());
            }
        }
        forecastRepository.save(forecast);
        log.info("Persisted forecast {} for request {} estimate={} kg/ha [{} - {}]",
                forecast.getId(), req.getId(), forecast.getEstimateKgHa(),
                forecast.getLowerKgHa(), forecast.getUpperKgHa());
    }

    public ForecastResponse getForecast(UUID requestId) {
        ForecastRequest req = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Forecast request not found: " + requestId));
        parcelGuard.assertCanAccessParcel(req.getParcelId());
        return toResponse(req);
    }

    public List<ForecastResponse> listForecasts(UUID parcelId, Integer campaign) {
        List<ForecastRequest> requests;
        if (parcelId != null && campaign != null) {
            parcelGuard.assertCanAccessParcel(parcelId);
            requests = requestRepository.findByParcelIdAndCampaignOrderByCreatedAtDesc(parcelId, campaign);
        } else if (parcelId != null) {
            parcelGuard.assertCanAccessParcel(parcelId);
            requests = requestRepository.findByParcelIdOrderByCreatedAtDesc(parcelId);
        } else if (campaign != null) {
            requests = requestRepository.findByCampaignOrderByCreatedAtDesc(campaign);
        } else {
            requests = requestRepository.findAllByOrderByCreatedAtDesc();
        }
        return requests.stream()
                .filter(r -> parcelGuard.canAccessParcel(r.getParcelId()))
                .map(this::toResponse)
                .toList();
    }

    private ForecastResponse toResponse(ForecastRequest req) {
        Forecast f = forecastRepository.findByRequestId(req.getId()).orElse(null);
        List<ForecastResponse.ShapItem> shaps = f == null
                ? Collections.emptyList()
                : f.getExplanations().stream()
                .map(e -> new ForecastResponse.ShapItem(e.getFeatureName(), e.getShapValue()))
                .toList();

        Map<String, String> sourceProvenance = Collections.emptyMap();
        if (req.getSourceProvenanceJson() != null && !req.getSourceProvenanceJson().isBlank()) {
            try {
                sourceProvenance = OBJECT_MAPPER.readValue(req.getSourceProvenanceJson(), PROVENANCE_MAP_TYPE);
            } catch (Exception ex) {
                log.debug("Could not parse stored source provenance for request {}: {}", req.getId(), ex.getMessage());
            }
        }

        return new ForecastResponse(
                req.getId(),
                f != null ? f.getId() : null,
                req.getParcelId(),
                req.getCampaign(),
                req.getForecastDate(),
                req.getFeatureSetId(),
                req.getDatasetVersion(),
                req.getModelVersion(),
                req.getStatus(),
                f != null ? f.getEstimateKgHa() : null,
                f != null ? f.getLowerKgHa() : null,
                f != null ? f.getUpperKgHa() : null,
                f != null ? f.getConfidence() : null,
                f != null ? f.getResultUri() : null,
                f != null ? f.getDurationMs() : null,
                f != null ? f.getDisclaimer() : disclaimer,
                req.getErrorCode(),
                req.getCreatedAt(),
                shaps,
                sourceProvenance
        );
    }
}

package ma.emsi.olivesmart.harvest.service;

import feign.FeignException;
import ma.emsi.olivesmart.common.events.HarvestValidatedEvent;
import ma.emsi.olivesmart.common.exception.BusinessRuleException;
import ma.emsi.olivesmart.common.exception.ResourceNotFoundException;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.harvest.client.FarmClient;
import ma.emsi.olivesmart.harvest.client.FarmParcelDto;
import ma.emsi.olivesmart.harvest.domain.Harvest;
import ma.emsi.olivesmart.harvest.domain.HarvestStatus;
import ma.emsi.olivesmart.harvest.dto.HarvestRequest;
import ma.emsi.olivesmart.harvest.dto.HarvestResponse;
import ma.emsi.olivesmart.harvest.messaging.HarvestPublisher;
import ma.emsi.olivesmart.harvest.repository.HarvestRepository;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class HarvestService {

    private final HarvestRepository harvestRepository;
    private final FarmClient farmClient;
    private final HarvestPublisher harvestPublisher;
    private final ParcelGuard parcelGuard;
    private final double minPlausibleYield;
    private final double maxPlausibleYield;

    public HarvestService(
            HarvestRepository harvestRepository,
            FarmClient farmClient,
            HarvestPublisher harvestPublisher,
            ParcelGuard parcelGuard,
            @Value("${olivesmart.harvest.min-plausible-yield-kg-ha:100.0}") double minPlausibleYield,
            @Value("${olivesmart.harvest.max-plausible-yield-kg-ha:25000.0}") double maxPlausibleYield
    ) {
        this.harvestRepository = harvestRepository;
        this.farmClient = farmClient;
        this.harvestPublisher = harvestPublisher;
        this.parcelGuard = parcelGuard;
        this.minPlausibleYield = minPlausibleYield;
        this.maxPlausibleYield = maxPlausibleYield;
    }

    @Transactional
    public HarvestResponse declareHarvest(HarvestRequest request) {
        parcelGuard.assertCanAccessParcel(request.parcelId());

        FarmParcelDto parcel;
        try {
            parcel = farmClient.getParcel(request.parcelId());
        } catch (FeignException.NotFound ex) {
            throw new ResourceNotFoundException("Parcel not found in farm-service: " + request.parcelId());
        } catch (FeignException.Forbidden ex) {
            throw new BusinessRuleException("Not authorized to access parcel " + request.parcelId(), 403);
        }

        if (parcel.areaHa() <= 0) {
            throw new BusinessRuleException("Parcel surface area is invalid: " + parcel.areaHa());
        }

        double yieldKgHa = Math.round((request.quantityKg() / parcel.areaHa()) * 100.0) / 100.0;
        if (yieldKgHa < minPlausibleYield || yieldKgHa > maxPlausibleYield) {
            throw new BusinessRuleException(String.format(
                    "Rendement aberrant détecté: %.2f kg/ha (plage plausible: %.0f - %.0f kg/ha)",
                    yieldKgHa, minPlausibleYield, maxPlausibleYield
            ));
        }

        Harvest harvest = new Harvest(
                null,
                request.parcelId(),
                request.campaign(),
                request.harvestDate(),
                request.quantityKg(),
                parcel.areaHa(),
                yieldKgHa,
                HarvestStatus.DECLARED,
                parcelGuard.getCurrentUsername(),
                null
        );
        return toResponse(harvestRepository.save(harvest));
    }

    public List<HarvestResponse> getHarvestsByParcel(UUID parcelId) {
        parcelGuard.assertCanAccessParcel(parcelId);
        return harvestRepository.findByParcelIdOrderByCampaignDescHarvestDateDesc(parcelId).stream()
                .map(this::toResponse)
                .toList();
    }

    public List<HarvestResponse> listHarvests(HarvestStatus status, Integer campaign) {
        List<Harvest> list;
        if (status != null && campaign != null) {
            list = harvestRepository.findByStatusAndCampaignOrderByHarvestDateDesc(status, campaign);
        } else if (status != null) {
            list = harvestRepository.findByStatusOrderByCampaignDesc(status);
        } else if (campaign != null) {
            list = harvestRepository.findByCampaignOrderByHarvestDateDesc(campaign);
        } else {
            list = harvestRepository.findAll();
        }
        return list.stream()
                .filter(h -> parcelGuard.canAccessParcel(h.getParcelId()))
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public HarvestResponse validateHarvest(UUID harvestId) {
        Harvest harvest = harvestRepository.findById(harvestId)
                .orElseThrow(() -> new ResourceNotFoundException("Harvest not found: " + harvestId));

        if (harvest.getStatus() != HarvestStatus.DECLARED) {
            throw new BusinessRuleException(
                    "Harvest " + harvestId + " cannot be validated (current status: " + harvest.getStatus() + ")",
                    409
            );
        }

        harvest.setStatus(HarvestStatus.VALIDATED);
        harvest.setValidatedAt(Instant.now());
        Harvest saved = harvestRepository.save(harvest);

        HarvestValidatedEvent event = new HarvestValidatedEvent(
                "harvest-val-" + saved.getId(),
                saved.getId(),
                saved.getParcelId(),
                saved.getCampaign(),
                saved.getQuantityKg(),
                saved.getAreaHa(),
                saved.getYieldKgHa(),
                parcelGuard.getCurrentUsername(),
                MDC.get("traceId"),
                Instant.now()
        );
        harvestPublisher.publishValidated(event);
        return toResponse(saved);
    }

    @Transactional
    public HarvestResponse rejectHarvest(UUID harvestId, String reason) {
        Harvest harvest = harvestRepository.findById(harvestId)
                .orElseThrow(() -> new ResourceNotFoundException("Harvest not found: " + harvestId));

        if (harvest.getStatus() != HarvestStatus.DECLARED) {
            throw new BusinessRuleException(
                    "Harvest " + harvestId + " cannot be rejected (current status: " + harvest.getStatus() + ")",
                    409
            );
        }

        harvest.setStatus(HarvestStatus.REJECTED);
        harvest.setRejectionReason(reason != null && !reason.isBlank() ? reason : "Rejetée par l'agronome");
        return toResponse(harvestRepository.save(harvest));
    }

    private HarvestResponse toResponse(Harvest h) {
        return new HarvestResponse(
                h.getId(),
                h.getParcelId(),
                h.getCampaign(),
                h.getHarvestDate(),
                h.getQuantityKg(),
                h.getAreaHa(),
                h.getYieldKgHa(),
                h.getStatus(),
                h.getDeclaredBy(),
                h.getValidatedAt(),
                h.getRejectionReason()
        );
    }
}

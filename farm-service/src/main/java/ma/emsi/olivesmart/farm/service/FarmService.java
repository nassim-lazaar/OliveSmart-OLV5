package ma.emsi.olivesmart.farm.service;

import ma.emsi.olivesmart.common.exception.AccessDeniedParcelException;
import ma.emsi.olivesmart.common.exception.BusinessRuleException;
import ma.emsi.olivesmart.common.exception.ResourceNotFoundException;
import ma.emsi.olivesmart.common.security.OliveRoles;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.farm.domain.Farm;
import ma.emsi.olivesmart.farm.domain.Parcel;
import ma.emsi.olivesmart.farm.dto.FarmRequest;
import ma.emsi.olivesmart.farm.dto.FarmResponse;
import ma.emsi.olivesmart.farm.dto.ParcelRequest;
import ma.emsi.olivesmart.farm.dto.ParcelResponse;
import ma.emsi.olivesmart.farm.mapper.FarmGeoMapper;
import ma.emsi.olivesmart.farm.repository.FarmRepository;
import ma.emsi.olivesmart.farm.repository.ParcelRepository;
import org.locationtech.jts.geom.Polygon;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class FarmService {

    private final FarmRepository farmRepository;
    private final ParcelRepository parcelRepository;
    private final FarmGeoMapper mapper;
    private final ParcelGuard parcelGuard;

    public FarmService(FarmRepository farmRepository,
                       ParcelRepository parcelRepository,
                       FarmGeoMapper mapper,
                       ParcelGuard parcelGuard) {
        this.farmRepository = farmRepository;
        this.parcelRepository = parcelRepository;
        this.mapper = mapper;
        this.parcelGuard = parcelGuard;
    }

    @Transactional
    public FarmResponse createFarm(FarmRequest request) {
        String ownerId = (request.ownerId() != null && !request.ownerId().isBlank())
                ? request.ownerId()
                : parcelGuard.getCurrentUsername();
        Farm saved = farmRepository.save(new Farm(null, request.name(), request.region(), ownerId));
        return mapper.toFarmResponse(saved);
    }

    public List<FarmResponse> listFarms() {
        List<Farm> farms = isPrivileged()
                ? farmRepository.findAll()
                : farmRepository.findByOwnerId(parcelGuard.getCurrentUsername());
        return farms.stream().map(mapper::toFarmResponse).toList();
    }

    @Transactional
    public ParcelResponse createParcel(ParcelRequest request) {
        Farm farm = farmRepository.findById(request.farmId())
                .orElseThrow(() -> new ResourceNotFoundException("Farm not found: " + request.farmId()));

        if (!parcelGuard.isPrivileged() && !farm.getOwnerId().equals(parcelGuard.getCurrentUsername())) {
            throw new AccessDeniedParcelException("Not authorized to add parcel to farm " + farm.getId());
        }

        if (request.areaHa() <= 0) {
            throw new BusinessRuleException("Parcel areaHa must be strictly positive");
        }
        double density = request.treeCount() / request.areaHa();
        if (density < 20 || density > 2500) {
            throw new BusinessRuleException("Implausible olive tree density (" + Math.round(density) + " trees/ha); expected between 20 and 2500 trees/ha");
        }

        Polygon polygon = mapper.toJtsPolygon(request.geometry());
        Parcel parcel = new Parcel(
                null,
                farm,
                request.name(),
                request.areaHa(),
                polygon,
                request.variety(),
                request.ageYears(),
                request.irrigationMode(),
                request.treeCount()
        );
        Parcel saved = parcelRepository.save(parcel);
        return mapper.toParcelResponse(saved);
    }

    public ParcelResponse getParcelById(UUID parcelId) {
        Parcel parcel = parcelRepository.findByIdWithFarm(parcelId)
                .orElseThrow(() -> new ResourceNotFoundException("Parcel not found: " + parcelId));
        parcelGuard.assertCanAccessParcel(parcel.getId(), parcel.getFarm().getOwnerId());
        return mapper.toParcelResponse(parcel);
    }

    public List<ParcelResponse> getParcelsByFarm(UUID farmId) {
        if (!farmRepository.existsById(farmId)) {
            throw new ResourceNotFoundException("Farm not found: " + farmId);
        }
        return parcelRepository.findByFarmIdWithFarm(farmId).stream()
                .filter(p -> parcelGuard.canAccessParcel(p.getId(), p.getFarm().getOwnerId()))
                .map(mapper::toParcelResponse)
                .toList();
    }

    public List<ParcelResponse> listParcels() {
        return parcelRepository.findAllWithFarm().stream()
                .filter(p -> parcelGuard.canAccessParcel(p.getId(), p.getFarm().getOwnerId()))
                .map(mapper::toParcelResponse)
                .toList();
    }

    private boolean isPrivileged() {
        return parcelGuard.hasRole(OliveRoles.ADMIN)
                || parcelGuard.hasRole(OliveRoles.AGRONOMIST)
                || parcelGuard.hasRole(OliveRoles.DATA_SCIENTIST);
    }
}

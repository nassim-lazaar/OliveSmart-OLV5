package ma.emsi.olivesmart.farm.repository;

import ma.emsi.olivesmart.farm.domain.Parcel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ParcelRepository extends JpaRepository<Parcel, UUID> {
    @Query("SELECT p FROM Parcel p JOIN FETCH p.farm WHERE p.farm.id = :farmId")
    List<Parcel> findByFarmIdWithFarm(@Param("farmId") UUID farmId);

    @Query("SELECT p FROM Parcel p JOIN FETCH p.farm WHERE p.id = :id")
    Optional<Parcel> findByIdWithFarm(@Param("id") UUID id);

    @Query("SELECT p FROM Parcel p JOIN FETCH p.farm")
    List<Parcel> findAllWithFarm();
}

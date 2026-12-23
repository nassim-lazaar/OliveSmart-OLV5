package ma.emsi.olivesmart.feature.domain;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Persistent cache entry for external agro-climate and Earth Observation API responses,
 * preventing redundant outbound calls for identical parcel coordinates and date windows.
 */
@Entity
@Table(name = "external_data_cache")
public class ExternalDataCacheEntry {

    @Id
    @Column(name = "cache_key", nullable = false, length = 180)
    private String cacheKey;

    @Column(name = "source", nullable = false, length = 30)
    private String source;

    @Enumerated(EnumType.STRING)
    @Column(name = "provenance", nullable = false, length = 20)
    private DataProvenance provenance;

    @Column(name = "payload_json", nullable = false, columnDefinition = "TEXT")
    private String payloadJson;

    @Column(name = "reason", length = 200)
    private String reason;

    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected ExternalDataCacheEntry() {
    }

    public ExternalDataCacheEntry(
            String cacheKey,
            String source,
            DataProvenance provenance,
            String payloadJson,
            String reason,
            Instant fetchedAt,
            Instant expiresAt
    ) {
        this.cacheKey = cacheKey;
        this.source = source;
        this.provenance = provenance;
        this.payloadJson = payloadJson;
        this.reason = reason;
        this.fetchedAt = fetchedAt;
        this.expiresAt = expiresAt;
    }

    public String getCacheKey() { return cacheKey; }
    public String getSource() { return source; }
    public DataProvenance getProvenance() { return provenance; }
    public String getPayloadJson() { return payloadJson; }
    public String getReason() { return reason; }
    public Instant getFetchedAt() { return fetchedAt; }
    public Instant getExpiresAt() { return expiresAt; }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }
}

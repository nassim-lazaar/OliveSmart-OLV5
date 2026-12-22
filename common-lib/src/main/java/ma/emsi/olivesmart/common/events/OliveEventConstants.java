package ma.emsi.olivesmart.common.events;

/**
 * Shared RabbitMQ topology constants for OliveSmart (OLV-5).
 * Matches Sprint 1 Section 5.2/5.3 and Sprint 2 event contracts.
 */
public final class OliveEventConstants {

    private OliveEventConstants() {
    }

    public static final String EXCHANGE = "olive.events";
    public static final String DLX_EXCHANGE = "olive.dlx";
    public static final String DLQ_QUEUE = "olive.dlq";
    public static final String DLQ_ROUTING_KEY = "dead-letter";

    // Routing keys
    public static final String RK_HARVEST_VALIDATED = "harvest.validated";
    public static final String RK_FEATURES_READY = "features.ready";
    public static final String RK_FEATURES_MISSING = "features.missing";
    public static final String RK_FORECAST_REQUESTED = "forecast.requested";
    public static final String RK_FORECAST_COMPLETED = "forecast.completed";
    public static final String RK_PLAN_GAP_DETECTED = "plan.gap.detected";

    // Queues
    public static final String Q_ML_FORECAST_REQUESTED = "q.ml.forecast.requested";
    public static final String Q_FORECAST_COMPLETED = "q.forecast.completed";
    public static final String Q_PLANNING_HARVEST_VALIDATED = "q.planning.harvest.validated";
    public static final String Q_PLANNING_FORECAST_COMPLETED = "q.planning.forecast.completed";
    public static final String Q_NOTIFICATION_EVENTS = "q.notification.events";
    public static final String Q_FEATURES_READY = "q.features.ready";
}

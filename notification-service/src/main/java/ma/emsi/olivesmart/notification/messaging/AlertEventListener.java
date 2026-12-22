package ma.emsi.olivesmart.notification.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.emsi.olivesmart.common.events.*;
import ma.emsi.olivesmart.notification.domain.NotificationType;
import ma.emsi.olivesmart.notification.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

@Configuration
class NotificationRabbitConfig {

    @Bean
    public TopicExchange oliveEventsExchange() {
        return new TopicExchange(OliveEventConstants.EXCHANGE, true, false);
    }

    @Bean
    public Queue notificationQueue() {
        return QueueBuilder.durable(OliveEventConstants.Q_NOTIFICATION_EVENTS)
                .withArgument("x-dead-letter-exchange", OliveEventConstants.DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", OliveEventConstants.DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding bindForecastCompleted(Queue notificationQueue, TopicExchange oliveEventsExchange) {
        return BindingBuilder.bind(notificationQueue).to(oliveEventsExchange)
                .with(OliveEventConstants.RK_FORECAST_COMPLETED);
    }

    @Bean
    public Binding bindPlanGapDetected(Queue notificationQueue, TopicExchange oliveEventsExchange) {
        return BindingBuilder.bind(notificationQueue).to(oliveEventsExchange)
                .with(OliveEventConstants.RK_PLAN_GAP_DETECTED);
    }

    @Bean
    public Binding bindFeaturesMissing(Queue notificationQueue, TopicExchange oliveEventsExchange) {
        return BindingBuilder.bind(notificationQueue).to(oliveEventsExchange)
                .with(OliveEventConstants.RK_FEATURES_MISSING);
    }
}

@Component
public class AlertEventListener {

    private static final Logger log = LoggerFactory.getLogger(AlertEventListener.class);

    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    public AlertEventListener(NotificationService notificationService, ObjectMapper objectMapper) {
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
    }

    @RabbitListener(queues = OliveEventConstants.Q_NOTIFICATION_EVENTS)
    public void onEvent(Message rawMessage,
                        @Header("amqp_receivedRoutingKey") String routingKey) throws Exception {
        byte[] body = rawMessage.getBody();
        switch (routingKey) {
            case OliveEventConstants.RK_FORECAST_COMPLETED -> {
                ForecastCompletedEvent ev = objectMapper.readValue(body, ForecastCompletedEvent.class);
                String msg = "FAILED".equalsIgnoreCase(ev.status())
                        ? String.format("Échec de la prévision (campagne %d, parcelle %s): %s",
                                ev.campaign(), ev.parcelId(), ev.errorCode())
                        : String.format("Prévision prête (campagne %d, parcelle %s): %.1f kg/ha [%.1f - %.1f kg/ha] (modèle %s). Sans garantie de rendement.",
                                ev.campaign(), ev.parcelId(),
                                ev.estimateKgHa() != null ? ev.estimateKgHa() : 0.0,
                                ev.lowerKgHa() != null ? ev.lowerKgHa() : 0.0,
                                ev.upperKgHa() != null ? ev.upperKgHa() : 0.0,
                                ev.modelVersion());
                notificationService.recordAlertIdempotently(
                        ev.jobId(), routingKey, ev.requestedBy(), ev.parcelId(), NotificationType.FORECAST_READY, msg
                );
            }
            case OliveEventConstants.RK_PLAN_GAP_DETECTED -> {
                PlanGapDetectedEvent ev = objectMapper.readValue(body, PlanGapDetectedEvent.class);
                String msg = String.format("Écart important détecté (campagne %d, parcelle %s, scénario %s): attendu %.1f kg vs réalisé %.1f kg (écart %.1f%%).",
                        ev.campaign(), ev.parcelId(), ev.scenarioType(), ev.expectedKg(), ev.actualKg(), ev.gapPct());
                notificationService.recordAlertIdempotently(
                        ev.jobId(), routingKey, ev.userId(), ev.parcelId(), NotificationType.PLAN_GAP, msg
                );
            }
            case OliveEventConstants.RK_FEATURES_MISSING -> {
                FeaturesMissingEvent ev = objectMapper.readValue(body, FeaturesMissingEvent.class);
                String msg = String.format("Données manquantes pour la parcelle %s (campagne %d, date %s): sources %s.",
                        ev.parcelId(), ev.campaign(), ev.forecastDate(), ev.missingSources());
                notificationService.recordAlertIdempotently(
                        ev.jobId(), routingKey, ev.requestedBy(), ev.parcelId(), NotificationType.MISSING_DATA, msg
                );
            }
            default -> log.warn("Ignoring unknown notification routing key: {}", routingKey);
        }
    }
}

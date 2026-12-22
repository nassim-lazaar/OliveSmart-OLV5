package ma.emsi.olivesmart.planning.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.emsi.olivesmart.common.events.ForecastCompletedEvent;
import ma.emsi.olivesmart.common.events.HarvestValidatedEvent;
import ma.emsi.olivesmart.common.events.OliveEventConstants;
import ma.emsi.olivesmart.common.events.PlanGapDetectedEvent;
import ma.emsi.olivesmart.planning.service.PlanningService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Configuration
class PlanningRabbitConfig {

    @Bean
    public TopicExchange oliveEventsExchange() {
        return new TopicExchange(OliveEventConstants.EXCHANGE, true, false);
    }

    @Bean
    public Queue harvestValidatedQueue() {
        return QueueBuilder.durable(OliveEventConstants.Q_PLANNING_HARVEST_VALIDATED)
                .withArgument("x-dead-letter-exchange", OliveEventConstants.DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", OliveEventConstants.DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue forecastCompletedPlanningQueue() {
        return QueueBuilder.durable(OliveEventConstants.Q_PLANNING_FORECAST_COMPLETED)
                .withArgument("x-dead-letter-exchange", OliveEventConstants.DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", OliveEventConstants.DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding bindHarvestValidated(Queue harvestValidatedQueue, TopicExchange oliveEventsExchange) {
        return BindingBuilder.bind(harvestValidatedQueue).to(oliveEventsExchange)
                .with(OliveEventConstants.RK_HARVEST_VALIDATED);
    }

    @Bean
    public Binding bindForecastCompletedPlanning(Queue forecastCompletedPlanningQueue, TopicExchange oliveEventsExchange) {
        return BindingBuilder.bind(forecastCompletedPlanningQueue).to(oliveEventsExchange)
                .with(OliveEventConstants.RK_FORECAST_COMPLETED);
    }

    @Bean
    public MessageConverter jacksonMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter messageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(messageConverter);
        return template;
    }
}

@Component
public class PlanningMessaging {

    private static final Logger log = LoggerFactory.getLogger(PlanningMessaging.class);

    private final RabbitTemplate rabbitTemplate;
    private final PlanningService planningService;

    public PlanningMessaging(RabbitTemplate rabbitTemplate, @Lazy PlanningService planningService) {
        this.rabbitTemplate = rabbitTemplate;
        this.planningService = planningService;
    }

    @RabbitListener(queues = OliveEventConstants.Q_PLANNING_HARVEST_VALIDATED)
    public void onHarvestValidated(HarvestValidatedEvent event) {
        log.info("Planning received harvest.validated jobId={} parcelId={} campaign={}",
                event.jobId(), event.parcelId(), event.campaign());
        planningService.handleHarvestValidated(event);
    }

    @RabbitListener(queues = OliveEventConstants.Q_PLANNING_FORECAST_COMPLETED)
    public void onForecastCompleted(ForecastCompletedEvent event) {
        log.info("Planning received forecast.completed jobId={} parcelId={} campaign={}",
                event.jobId(), event.parcelId(), event.campaign());
        planningService.handleForecastCompleted(event);
    }

    public void publishPlanGapDetected(PlanGapDetectedEvent event) {
        rabbitTemplate.convertAndSend(OliveEventConstants.EXCHANGE, OliveEventConstants.RK_PLAN_GAP_DETECTED, event);
        log.warn("Published plan.gap.detected parcelId={} campaign={} gapPct={}%",
                event.parcelId(), event.campaign(), event.gapPct());
    }
}

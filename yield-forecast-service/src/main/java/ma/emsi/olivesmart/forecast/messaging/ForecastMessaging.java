package ma.emsi.olivesmart.forecast.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.emsi.olivesmart.common.events.ForecastCompletedEvent;
import ma.emsi.olivesmart.common.events.ForecastRequestedEvent;
import ma.emsi.olivesmart.common.events.OliveEventConstants;
import ma.emsi.olivesmart.forecast.service.ForecastOrchestrator;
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
class ForecastRabbitConfig {

    @Bean
    public TopicExchange oliveEventsExchange() {
        return new TopicExchange(OliveEventConstants.EXCHANGE, true, false);
    }

    @Bean
    public Queue forecastCompletedQueue() {
        return QueueBuilder.durable(OliveEventConstants.Q_FORECAST_COMPLETED)
                .withArgument("x-dead-letter-exchange", OliveEventConstants.DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", OliveEventConstants.DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding bindForecastCompleted(Queue forecastCompletedQueue, TopicExchange oliveEventsExchange) {
        return BindingBuilder.bind(forecastCompletedQueue).to(oliveEventsExchange)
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
public class ForecastMessaging {

    private static final Logger log = LoggerFactory.getLogger(ForecastMessaging.class);

    private final RabbitTemplate rabbitTemplate;
    private final ForecastOrchestrator orchestrator;

    public ForecastMessaging(RabbitTemplate rabbitTemplate, @Lazy ForecastOrchestrator orchestrator) {
        this.rabbitTemplate = rabbitTemplate;
        this.orchestrator = orchestrator;
    }

    public void publishForecastRequested(ForecastRequestedEvent event) {
        rabbitTemplate.convertAndSend(OliveEventConstants.EXCHANGE, OliveEventConstants.RK_FORECAST_REQUESTED, event);
        log.info("Published forecast.requested jobId={} requestId={} modelVersion={}",
                event.jobId(), event.requestId(), event.modelVersion());
    }

    @RabbitListener(queues = OliveEventConstants.Q_FORECAST_COMPLETED)
    public void onForecastCompleted(ForecastCompletedEvent event) {
        log.info("Received forecast.completed jobId={} requestId={} status={}",
                event.jobId(), event.requestId(), event.status());
        orchestrator.handleForecastCompleted(event);
    }
}

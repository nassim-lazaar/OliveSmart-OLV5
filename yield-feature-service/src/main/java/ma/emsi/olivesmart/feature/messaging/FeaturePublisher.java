package ma.emsi.olivesmart.feature.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.emsi.olivesmart.common.events.FeaturesMissingEvent;
import ma.emsi.olivesmart.common.events.FeaturesReadyEvent;
import ma.emsi.olivesmart.common.events.OliveEventConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

@Configuration
class FeatureRabbitConfig {

    @Bean
    public TopicExchange oliveEventsExchange() {
        return new TopicExchange(OliveEventConstants.EXCHANGE, true, false);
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
public class FeaturePublisher {

    private static final Logger log = LoggerFactory.getLogger(FeaturePublisher.class);
    private final RabbitTemplate rabbitTemplate;

    public FeaturePublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publishFeaturesReady(FeaturesReadyEvent event) {
        rabbitTemplate.convertAndSend(OliveEventConstants.EXCHANGE, OliveEventConstants.RK_FEATURES_READY, event);
        log.info("Published features.ready featureSetId={} parcelId={} version={}",
                event.featureSetId(), event.parcelId(), event.version());
    }

    public void publishFeaturesMissing(FeaturesMissingEvent event) {
        rabbitTemplate.convertAndSend(OliveEventConstants.EXCHANGE, OliveEventConstants.RK_FEATURES_MISSING, event);
        log.warn("Published features.missing parcelId={} missingSources={}",
                event.parcelId(), event.missingSources());
    }
}

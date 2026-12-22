package ma.emsi.olivesmart.harvest.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.emsi.olivesmart.common.events.HarvestValidatedEvent;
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
class HarvestRabbitConfig {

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
public class HarvestPublisher {

    private static final Logger log = LoggerFactory.getLogger(HarvestPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public HarvestPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publishValidated(HarvestValidatedEvent event) {
        rabbitTemplate.convertAndSend(
                OliveEventConstants.EXCHANGE,
                OliveEventConstants.RK_HARVEST_VALIDATED,
                event
        );
        log.info("Published {} for harvestId={} parcelId={} campaign={} yieldKgHa={}",
                OliveEventConstants.RK_HARVEST_VALIDATED, event.harvestId(),
                event.parcelId(), event.campaign(), event.yieldKgHa());
    }
}

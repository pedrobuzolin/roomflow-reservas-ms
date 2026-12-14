package br.com.roomflow.reservas_ms.messaging;

import br.com.roomflow.reservas_ms.config.RabbitConfig;
import br.com.roomflow.reservas_ms.event.ReservaCriadaEvent;
import br.com.roomflow.reservas_ms.event.ReservaRegistradaEvent;
import br.com.roomflow.reservas_ms.model.Reserva;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReservaEventosPublisher {
    public static final String ROUTING_KEY_CRIADA = "reserva.criada";
    public static final String TOPICO_REGISTRADAS = "reservas.registradas";

    private final RabbitTemplate rabbitTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper mapper;

    public void publicar(Reserva reserva) {
        publicarReservaCriada(reserva);
        publicarReservaRegistrada(reserva);
    }

    private void publicarReservaCriada(Reserva reserva) {
        try {
            ReservaCriadaEvent evento = ReservaCriadaEvent.de(reserva);
            rabbitTemplate.convertAndSend(
                    RabbitConfig.EXCHANGE_RESERVAS,
                    ROUTING_KEY_CRIADA,
                    mapper.writeValueAsString(evento));
            log.info("ReservaCriada publicada no RabbitMQ: eventId={}, reservaId={}",
                    evento.eventId(), reserva.getId());
        } catch (Exception e) {
            log.error("Falha ao publicar ReservaCriada da reserva {}: {}", reserva.getId(), e.getMessage(), e);
        }
    }

    private void publicarReservaRegistrada(Reserva reserva) {
        try {
            ReservaRegistradaEvent evento = ReservaRegistradaEvent.de(reserva);
            // A chave de partição é a sala: todos os eventos da mesma sala caem na mesma partição
            // e são lidos na ordem em que foram publicados.
            String chave = String.valueOf(reserva.getSalaId());

            kafkaTemplate.send(TOPICO_REGISTRADAS, chave, mapper.writeValueAsString(evento))
                    .whenComplete((resultado, erro) -> {
                        if (erro != null) {
                            log.error("Falha ao publicar ReservaRegistrada da reserva {}: {}",
                                    reserva.getId(), erro.getMessage(), erro);
                        } else {
                            log.info("ReservaRegistrada publicada no Kafka: eventId={}, reservaId={}, particao={}, offset={}",
                                    evento.eventId(), reserva.getId(),
                                    resultado.getRecordMetadata().partition(),
                                    resultado.getRecordMetadata().offset());
                        }
                    });
        } catch (Exception e) {
            log.error("Falha ao publicar ReservaRegistrada da reserva {}: {}", reserva.getId(), e.getMessage(), e);
        }
    }
}

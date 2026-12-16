package br.com.roomflow.reservas_ms.messaging;

import br.com.roomflow.reservas_ms.IntegrationTestBase;
import br.com.roomflow.reservas_ms.config.RabbitConfig;
import br.com.roomflow.reservas_ms.event.ReservaCriadaEvent;
import br.com.roomflow.reservas_ms.event.ReservaRegistradaEvent;
import br.com.roomflow.reservas_ms.model.Reserva;
import br.com.roomflow.reservas_ms.repository.ReservaRepository;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@Testcontainers
@SpringBootTest
@DirtiesContext
class ReservaEventosIT extends IntegrationTestBase {
    private static final String FILA_DE_TESTE = "teste.reserva-criada";
    private static final LocalDateTime INICIO = LocalDate.now().plusDays(1).atTime(9, 0);
    private static final LocalDateTime FIM = INICIO.plusMinutes(90);

    @Container
    @ServiceConnection
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4-management");

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    @Autowired
    private ReservaEventosPublisher publisher;
    @Autowired
    private ReservaRepository repository;
    @Autowired
    private AmqpAdmin amqpAdmin;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private ObjectMapper mapper;

    @BeforeAll
    static void criarTopicoComTresParticoes() throws Exception {
        Map<String, Object> config = Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(config)) {
            admin.createTopics(List.of(new NewTopic(ReservaEventosPublisher.TOPICO_REGISTRADAS, 3, (short) 1)))
                    .all().get(30, TimeUnit.SECONDS);
        }
    }

    @BeforeEach
    void limparReservas() {
        repository.deleteAll();
    }

    @DisplayName("Então deve executar com sucesso")
    @Nested
    class Sucesso {
        @DisplayName("Dado uma reserva criada, então o ReservaCriada chega ao RabbitMQ com os dados da reserva")
        @Test
        void publicaReservaCriadaNoRabbitMQ() throws Exception {
            TopicExchange exchange = new TopicExchange(RabbitConfig.EXCHANGE_RESERVAS, true, false);
            Queue fila = new Queue(FILA_DE_TESTE, true, false, true);
            amqpAdmin.declareExchange(exchange);
            amqpAdmin.declareQueue(fila);
            amqpAdmin.declareBinding(BindingBuilder.bind(fila).to(exchange).with(ReservaEventosPublisher.ROUTING_KEY_CRIADA));

            Reserva reserva = repository.saveAndFlush(new Reserva(7L, 3L, INICIO, FIM));
            publisher.publicar(reserva);

            Message mensagem = rabbitTemplate.receive(FILA_DE_TESTE, 10_000);
            assertNotNull(mensagem, "O ReservaCriada não chegou à fila em 10 segundos");

            ReservaCriadaEvent evento = mapper.readValue(
                    new String(mensagem.getBody(), StandardCharsets.UTF_8), ReservaCriadaEvent.class);
            assertNotNull(evento.eventId());
            assertEquals(1, evento.versao());
            assertEquals(reserva.getId(), evento.reservaId());
            assertEquals(7L, evento.salaId());
            assertEquals(3L, evento.usuarioId());
            assertEquals(INICIO, evento.dataInicio());
            assertEquals(FIM, evento.dataFim());
        }

        @DisplayName("Dado uma reserva criada, então o ReservaRegistrada chega ao Kafka com o id da sala como chave")
        @Test
        void publicaReservaRegistradaNoKafka() {
            Reserva reserva = repository.saveAndFlush(new Reserva(8L, 3L, INICIO, FIM));
            publisher.publicar(reserva);

            ConsumerRecord<String, String> registro = aguardarRegistroDaReserva(reserva.getId());
            assertNotNull(registro, "O ReservaRegistrada não chegou ao tópico em 20 segundos");

            assertEquals("8", registro.key());
            ReservaRegistradaEvent evento = mapper.readValue(registro.value(), ReservaRegistradaEvent.class);
            assertNotNull(evento.eventId());
            assertEquals(1, evento.versao());
            assertEquals(reserva.getId(), evento.reservaId());
            assertEquals("ATIVA", evento.statusReserva());
        }
    }

    private ConsumerRecord<String, String> aguardarRegistroDaReserva(Long reservaId) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "teste-" + System.nanoTime(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            consumer.subscribe(List.of(ReservaEventosPublisher.TOPICO_REGISTRADAS));
            long limite = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < limite) {
                for (ConsumerRecord<String, String> registro : consumer.poll(Duration.ofMillis(500))) {
                    ReservaRegistradaEvent evento = mapper.readValue(registro.value(), ReservaRegistradaEvent.class);
                    if (reservaId.equals(evento.reservaId())) {
                        return registro;
                    }
                }
            }
        }
        return null;
    }
}

package br.com.roomflow.reservas_ms.service;

import br.com.roomflow.reservas_ms.IntegrationTestBase;
import br.com.roomflow.reservas_ms.dto.SalaDto;
import br.com.roomflow.reservas_ms.dto.SolicitacaoReservaDto;
import br.com.roomflow.reservas_ms.exception.ConflitoException;
import br.com.roomflow.reservas_ms.http.SalaClient;
import br.com.roomflow.reservas_ms.http.UsuarioClient;
import br.com.roomflow.reservas_ms.messaging.ReservaEventosPublisher;
import br.com.roomflow.reservas_ms.model.Reserva;
import br.com.roomflow.reservas_ms.repository.ReservaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
class ReservaConcorrenciaIT extends IntegrationTestBase {
    private static final Long SALA = 1L;
    private static final int TENTATIVAS = 10;
    private static final LocalDateTime INICIO = LocalDate.now().plusDays(1).atTime(9, 0);
    private static final LocalDateTime FIM = INICIO.plusHours(1);

    private enum Resultado {CRIADA, CONFLITO, FALHA_DE_CONCORRENCIA}

    @MockitoBean
    private SalaClient salaClient;
    @MockitoBean
    private UsuarioClient usuarioClient;
    @MockitoBean
    private ReservaEventosPublisher eventosPublisher;

    @Autowired
    private ReservaService service;
    @Autowired
    private ReservaRepository repository;

    @BeforeEach
    void prepararCenario() {
        repository.deleteAll();
        when(salaClient.verificaSala(SALA)).thenReturn(new SalaDto(SALA, "Sala Azul", 20, true));
    }

    @Test
    @DisplayName("Dado 10 requisições simultâneas para a mesma sala e período, então só uma reserva é criada")
    void soUmaReservaSimultaneaVence() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(TENTATIVAS);
        CountDownLatch largada = new CountDownLatch(1);
        List<Future<Resultado>> disputas = new ArrayList<>();

        try {
            for (int i = 0; i < TENTATIVAS; i++) {
                long usuarioId = 100 + i;
                disputas.add(pool.submit(() -> {
                    largada.await();
                    try {
                        service.criarReserva(new SolicitacaoReservaDto(SALA, usuarioId, INICIO, FIM));
                        return Resultado.CRIADA;
                    } catch (ConflitoException e) {
                        return Resultado.CONFLITO;
                    } catch (ConcurrencyFailureException e) {
                        return Resultado.FALHA_DE_CONCORRENCIA;
                    }
                }));
            }

            largada.countDown();

            List<Resultado> resultados = new ArrayList<>();
            for (Future<Resultado> disputa : disputas) {
                resultados.add(disputa.get(60, TimeUnit.SECONDS));
            }

            Map<Resultado, Long> contagem = resultados.stream()
                    .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
            System.out.println("Resultado da disputa pela sala: " + contagem);

            assertEquals(1L, contagem.getOrDefault(Resultado.CRIADA, 0L));
            assertEquals(1, repository.count());
            verify(eventosPublisher, times(1)).publicar(any(Reserva.class));
        } finally {
            pool.shutdownNow();
        }
    }
}


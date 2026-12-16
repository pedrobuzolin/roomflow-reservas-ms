package br.com.roomflow.reservas_ms.repository;

import br.com.roomflow.reservas_ms.IntegrationTestBase;
import br.com.roomflow.reservas_ms.model.Reserva;
import br.com.roomflow.reservas_ms.model.StatusReserva;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class ReservaSobreposicaoIT extends IntegrationTestBase {
    private static final Long SALA = 1L;
    private static final Long OUTRA_SALA = 2L;
    private static final Long USUARIO = 10L;
    private static final LocalDateTime DIA = LocalDate.now().plusDays(1).atStartOfDay();

    @Autowired
    private ReservaRepository repository;

    @BeforeEach
    void limparReservas() {
        repository.deleteAll();
    }

    private static LocalDateTime hora(int hora) {
        return DIA.plusHours(hora);
    }

    private static Reserva reserva(Long sala, int inicio, int fim) {
        return new Reserva(sala, USUARIO, hora(inicio), hora(fim));
    }

    @DisplayName("Então deve executar com sucesso")
    @Nested
    class Sucesso {
        @DisplayName("Dado uma reserva das 9h às 11h, então reservas consecutivas (7h às 9h e 11h às 13h) são permitidas")
        @Test
        void permiteReservasConsecutivas() {
            repository.saveAndFlush(reserva(SALA, 9, 11));

            repository.saveAndFlush(reserva(SALA, 11, 13));
            repository.saveAndFlush(reserva(SALA, 7, 9));

            assertEquals(3, repository.count());
        }

        @DisplayName("Dado o mesmo período em salas diferentes, então as duas reservas são permitidas")
        @Test
        void permiteMesmoPeriodoEmOutraSala() {
            repository.saveAndFlush(reserva(SALA, 9, 11));

            repository.saveAndFlush(reserva(OUTRA_SALA, 9, 11));

            assertEquals(2, repository.count());
        }

        @DisplayName("Dado uma reserva cancelada, então ela não bloqueia a sala")
        @Test
        void reservaCanceladaNaoBloqueiaASala() {
            Reserva primeira = repository.saveAndFlush(reserva(SALA, 9, 11));
            primeira.marcarReservaComoCancelada();
            repository.saveAndFlush(primeira);

            Reserva segunda = repository.saveAndFlush(reserva(SALA, 9, 11));

            assertEquals(StatusReserva.CANCELADA, repository.findById(primeira.getId()).orElseThrow().getStatusReserva());
            assertEquals(StatusReserva.ATIVA, repository.findById(segunda.getId()).orElseThrow().getStatusReserva());
        }
    }

    @DisplayName("Então deve falhar")
    @Nested
    class Falha {
        @DisplayName("Dado uma reserva ativa das 9h às 11h, então o banco rejeita qualquer período que se cruze na mesma sala")
        @ParameterizedTest(name = "reserva das {0}h às {1}h cruza com a existente (9h às 11h)")
        @CsvSource({"9,11", "8,10", "10,12", "10,11", "8,12"})
        void rejeitaPeriodosQueSeCruzam(int inicio, int fim) {
            repository.saveAndFlush(reserva(SALA, 9, 11));

            DataIntegrityViolationException erro = assertThrows(DataIntegrityViolationException.class,
                    () -> repository.saveAndFlush(reserva(SALA, inicio, fim)));

            assertTrue(erro.getMostSpecificCause().getMessage().contains("reservas_sem_sobreposicao"));
            assertEquals(1, repository.count());
        }
    }
}

package br.com.roomflow.reservas_ms.event;

import br.com.roomflow.reservas_ms.model.Reserva;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

public record ReservaCriadaEvent(
        UUID eventId,
        int versao,
        Instant ocorridoEm,
        Long reservaId,
        Long salaId,
        Long usuarioId,
        LocalDateTime dataInicio,
        LocalDateTime dataFim) {

    public static final int VERSAO = 1;

    public static ReservaCriadaEvent de(Reserva reserva) {
        return new ReservaCriadaEvent(
                UUID.randomUUID(),
                VERSAO,
                Instant.now(),
                reserva.getId(),
                reserva.getSalaId(),
                reserva.getUsuarioId(),
                reserva.getDataInicio(),
                reserva.getDataFim());
    }
}

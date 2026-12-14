package br.com.roomflow.reservas_ms.event;

import br.com.roomflow.reservas_ms.model.Reserva;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

public record ReservaRegistradaEvent(
        UUID eventId,
        int versao,
        Instant ocorridoEm,
        Long reservaId,
        Long salaId,
        Long usuarioId,
        LocalDateTime dataInicio,
        LocalDateTime dataFim,
        String statusReserva) {

    public static final int VERSAO = 1;

    public static ReservaRegistradaEvent de(Reserva reserva) {
        return new ReservaRegistradaEvent(
                UUID.randomUUID(),
                VERSAO,
                Instant.now(),
                reserva.getId(),
                reserva.getSalaId(),
                reserva.getUsuarioId(),
                reserva.getDataInicio(),
                reserva.getDataFim(),
                reserva.getStatusReserva().name());
    }
}

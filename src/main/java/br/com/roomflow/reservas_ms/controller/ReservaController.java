package br.com.roomflow.reservas_ms.controller;

import br.com.roomflow.reservas_ms.dto.ReservaDto;
import br.com.roomflow.reservas_ms.dto.SalaDto;
import br.com.roomflow.reservas_ms.dto.SolicitacaoReservaDto;
import br.com.roomflow.reservas_ms.service.ReservaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1/reservas")
@RequiredArgsConstructor
@Tag(name = "Reservas", description = "Criação, consulta e cancelamento de reservas. Datas no formato ISO-8601, como 2030-01-10T09:00:00.")
public class ReservaController {
    private final ReservaService service;

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Lista todas as reservas", description = "Somente ADMIN. Paginado e ordenado por data de início.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Página de reservas"),
            @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado"),
            @ApiResponse(responseCode = "403", description = "O usuário não é ADMIN")
    })
    public ResponseEntity<Page<ReservaDto>> listarTodasReservas (@PageableDefault(size = 20, sort = "dataInicio") Pageable pageable) {
        Page<ReservaDto> reservas = service.listarTodasReservas(pageable);
        return ResponseEntity.ok(reservas);
    }

    @GetMapping("/ativas")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Lista as reservas ativas", description = "Somente ADMIN. Paginado e ordenado por data de início.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Página de reservas ativas"),
            @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado"),
            @ApiResponse(responseCode = "403", description = "O usuário não é ADMIN")
    })
    public ResponseEntity<Page<ReservaDto>> listarReservasAtivas (@PageableDefault(size = 20, sort = "dataInicio") Pageable pageable) {
        Page<ReservaDto> reservasAtivas = service.listarReservasAtivas(pageable);
        return ResponseEntity.ok(reservasAtivas);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN') or @reservaAcesso.ehDono(#id, authentication)")
    @Operation(summary = "Busca uma reserva por id", description = "ADMIN, ou o dono da reserva.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Reserva encontrada"),
            @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado"),
            @ApiResponse(responseCode = "403", description = "Nem ADMIN nem o dono da reserva"),
            @ApiResponse(responseCode = "404", description = "Reserva inexistente")
    })
    public ResponseEntity<ReservaDto> buscarReservaPorId (@PathVariable Long id) {
        return ResponseEntity.ok(service.buscarReservaPorId(id));
    }

    @GetMapping("/periodo")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Lista as reservas que cruzam um período", description = "Somente ADMIN. Paginado.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Página de reservas do período"),
            @ApiResponse(responseCode = "400", description = "Datas ausentes ou inválidas"),
            @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado"),
            @ApiResponse(responseCode = "403", description = "O usuário não é ADMIN")
    })
    public ResponseEntity<Page<ReservaDto>> buscarReservasPorPeriodo (
            @Parameter(description = "Início do período (ISO-8601)", example = "2030-01-10T09:00:00")
            @RequestParam("dataInicio") LocalDateTime dataInicio,
            @Parameter(description = "Fim do período (ISO-8601)", example = "2030-01-10T18:00:00")
            @RequestParam("dataFim") LocalDateTime dataFim,
            @PageableDefault(size = 20, sort = "dataInicio") Pageable pageable) {
        Page<ReservaDto> reservasPorPeriodo = service.buscarReservasPorPeriodo(dataInicio, dataFim, pageable);
        return ResponseEntity.ok(reservasPorPeriodo);
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN') or #dto.usuarioId().toString() == authentication.name")
    @Operation(summary = "Cria uma reserva",
            description = "ADMIN, ou USER reservando para si mesmo (usuarioId igual ao sub do token). Valida o usuário no usuarios-ms e a sala no salas-ms, e publica os eventos ReservaCriada (RabbitMQ) e ReservaRegistrada (Kafka). O id da nova reserva vem no header Location.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Reserva criada"),
            @ApiResponse(responseCode = "400", description = "Dados inválidos, período invertido ou sala inativa"),
            @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado"),
            @ApiResponse(responseCode = "403", description = "Tentativa de reservar em nome de outro usuário"),
            @ApiResponse(responseCode = "404", description = "Usuário ou sala inexistente"),
            @ApiResponse(responseCode = "409", description = "A sala já está reservada neste período"),
            @ApiResponse(responseCode = "503", description = "O usuarios-ms ou o salas-ms não respondeu")
    })
    public ResponseEntity<Void> criarReserva(@RequestBody @Valid SolicitacaoReservaDto dto,
                                             @Parameter(hidden = true) UriComponentsBuilder uriBuilder) {
        Long id = service.criarReserva(dto);
        URI location = uriBuilder.path("/api/v1/reservas/{id}").buildAndExpand(id).toUri();
        return ResponseEntity.created(location).build();
    }

    @PatchMapping("/cancelar/{id}")
    @PreAuthorize("hasRole('ADMIN') or @reservaAcesso.ehDono(#id, authentication)")
    @Operation(summary = "Cancela uma reserva futura", description = "ADMIN, ou o dono da reserva. Só é possível antes do início.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Reserva cancelada"),
            @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado"),
            @ApiResponse(responseCode = "403", description = "Nem ADMIN nem o dono da reserva"),
            @ApiResponse(responseCode = "404", description = "Reserva inexistente"),
            @ApiResponse(responseCode = "409", description = "Reserva já cancelada, em andamento ou encerrada")
    })
    public ResponseEntity<Void> cancelarReserva(@PathVariable Long id) {
        service.cancelarReserva(id);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/salas-disponiveis")
    @Operation(summary = "Lista as salas disponíveis em um período", description = "Qualquer usuário autenticado. Salas ativas sem reserva ativa que cruze o período. Paginado.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Página de salas disponíveis"),
            @ApiResponse(responseCode = "400", description = "Datas ausentes ou inválidas"),
            @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado"),
            @ApiResponse(responseCode = "503", description = "O salas-ms não respondeu")
    })
    public ResponseEntity<Page<SalaDto>> listarSalasDisponiveis(
            @Parameter(description = "Início do período (ISO-8601)", example = "2030-01-10T09:00:00")
            @RequestParam("dataInicio") LocalDateTime dataInicio,
            @Parameter(description = "Fim do período (ISO-8601)", example = "2030-01-10T10:00:00")
            @RequestParam("dataFim") LocalDateTime dataFim,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(service.listarSalasDisponiveis(dataInicio, dataFim, pageable));
    }
}
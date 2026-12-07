package br.com.roomflow.reservas_ms.security;

import br.com.roomflow.reservas_ms.repository.ReservaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Regra "dono da reserva", usada no @PreAuthorize do controller:
 *   @reservaAcesso.ehDono(#id, authentication)
 * Compara o usuarioId gravado na reserva com o "sub" do token.
 * É isto que impede o USER 2 de ver ou cancelar a reserva do USER 1 trocando o id na URL.
 */
@Component("reservaAcesso")
@RequiredArgsConstructor
public class ReservaAcesso {
    private final ReservaRepository repository;

    @Transactional(readOnly = true)
    public boolean ehDono(Long reservaId, Authentication authentication) {
        return repository.findById(reservaId)
                .map(reserva -> String.valueOf(reserva.getUsuarioId()).equals(authentication.getName()))
                .orElse(true);
    }
}

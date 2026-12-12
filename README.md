# reservas-ms

Microsserviço de reservas do [Roomflow](https://github.com/pedrobuzolin/roomflow-microsservicos), um sistema de reserva de salas. Para rodar o conjunto completo, use o repositório central.

- **Porta:** 8084
- **Banco:** PostgreSQL `roomflow_reservas`, gerenciado com Flyway
- **Stack:** Java 26, Spring Boot 4.1, Spring Data JPA, Spring Security (OAuth2 Resource Server), OpenFeign
- **Depende de:** usuarios-ms e salas-ms (chamadas HTTP síncronas)

## Endpoints

Base: `/api/v1/reservas`

| Método | Rota | Acesso | Descrição | Resposta |
|---|---|---|---|---|
| GET | `/` | ADMIN | Lista todas as reservas (paginado) | 200, 401, 403 |
| GET | `/ativas` | ADMIN | Lista as reservas ativas (paginado) | 200, 401, 403 |
| GET | `/{id}` | ADMIN ou dono da reserva | Busca reserva por id | 200, 401, 403, 404 |
| GET | `/periodo?dataInicio=&dataFim=` | ADMIN | Reservas que cruzam o período | 200, 400, 401, 403 |
| GET | `/salas-disponiveis?dataInicio=&dataFim=` | Autenticado | Salas ativas sem reserva ativa no período (paginado) | 200, 400, 401, 503 |
| POST | `/` | ADMIN, ou USER reservando para si mesmo | Cria reserva (`salaId`, `usuarioId`, `dataInicio`, `dataFim`) | 201, 400, 401, 403, 404, 409, 503 |
| PATCH | `/cancelar/{id}` | ADMIN ou dono da reserva | Cancela uma reserva futura | 200, 401, 403, 404, 409 |

Datas no formato ISO, por exemplo `2030-01-10T09:00:00`. Todas as chamadas exigem o header `Authorization: Bearer <token>`.

## Segurança

Este serviço **não emite tokens**: ele valida o JWT emitido pelo [usuarios-ms](https://github.com/pedrobuzolin/roomflow-usuarios-ms), conferindo assinatura (HS256 com o `JWT_SECRET`), emissor e validade, sem guardar sessão. A claim `perfil` vira a *role* `ROLE_USER` ou `ROLE_ADMIN`.

Como as regras dependem do dado, ficam nos métodos do controller, com `@PreAuthorize`:

- **Criar reserva:** `ADMIN` ou `usuarioId` do corpo igual ao `sub` do token. Assim, ninguém reserva em nome de outra pessoa.
- **Consultar e cancelar:** `ADMIN` ou **dono da reserva**. A classe `ReservaAcesso` compara o `usuarioId` gravado na reserva com o `sub` do token, o que impede um usuário de ver ou cancelar a reserva de outro trocando o id na URL. Se a reserva não existe, a decisão fica com o service, que responde 404.
- **Listagens gerais:** só `ADMIN`.

### Repasse do token

Ao criar uma reserva, o serviço consulta o usuarios-ms e o salas-ms. Um `RequestInterceptor` do Feign copia o `Authorization` de quem chamou, para que os outros serviços saibam **quem** está pedindo e apliquem as próprias regras. Funciona porque a chamada Feign roda na mesma thread da requisição (sem `@Async`).

Sem token, ou com token inválido ou expirado, a resposta é 401. Sem permissão, 403. Os dois saem em `ProblemDetail`.

## Regras

- **Sem sobreposição:** uma sala não pode ter duas reservas ativas em períodos que se cruzam. A regra é garantida pelo banco (*exclusion constraint* com intervalo semiaberto `[início, fim)`). Reservas consecutivas, como 9h–10h e 10h–11h, são permitidas. Reservas canceladas não bloqueiam a sala.
- **Ao criar**, o serviço consulta o usuarios-ms (404 se o usuário não existe ou está inativo) e o salas-ms (404 se a sala não existe, 400 se está inativa). Se algum deles não responder, a resposta é 503.
- **Cancelar** só é possível antes do início da reserva. Reserva já cancelada, em andamento ou encerrada devolve 409.
- A reserva guarda apenas `salaId` e `usuarioId`, sem chave estrangeira, porque os dados vivem em outros bancos.
- Erros seguem o padrão `ProblemDetail` (RFC 9457).

## Configuração

| Variável | Descrição | Padrão |
|---|---|---|
| `DB_HOST` | Host e porta do PostgreSQL (execução fora do Docker, ex.: `localhost:5435`) | — |
| `DB_USER` / `DB_PASSWORD` | Credenciais do banco | — |
| `JWT_SECRET` | Segredo de validação, com no mínimo 32 caracteres. **Igual ao do usuarios-ms** | — |
| `USUARIOS_URL` | Endereço do usuarios-ms | `http://localhost:8082` |
| `SALAS_URL` | Endereço do salas-ms | `http://localhost:8083` |

Timeouts das chamadas entre serviços: 2s para conexão e 3s para leitura.

## Como rodar isoladamente

Suba antes o usuarios-ms e o salas-ms, cada um pelo seu compose, com o mesmo `JWT_SECRET`. Em seguida, defina as variáveis de ambiente do sistema (o Docker Compose as lê do terminal em que roda). No Windows, com PowerShell:

```powershell
setx DB_USER "roomflow"
setx DB_PASSWORD "troque-esta-senha"
setx JWT_SECRET "troque-por-um-segredo-com-no-minimo-32-caracteres"
```

O `setx` só vale para terminais abertos **depois** dele: feche e abra o PowerShell. Em Linux e macOS, use `export NOME=valor` no terminal atual. Depois:

```bash
docker compose up --build
```

O compose sobe a aplicação e o banco (porta 5435 no host) e alcança os outros serviços pelo `host.docker.internal`. Para o conjunto completo na mesma rede, use o compose do repositório central. Para rodar pela IDE, reinicie-a depois de definir as variáveis (ela só lê o ambiente ao abrir) e acrescente `DB_HOST=localhost:5435` na configuração de execução do serviço, porque cada serviço usa uma porta de banco diferente.

## Testes

```bash
./mvnw test
```

Cobrem a entidade, o service (com os clients mockados) e o controller, este com tokens simulados (`jwt()` do `spring-security-test`). A sobreposição de horários, que depende do PostgreSQL, será testada com Testcontainers.

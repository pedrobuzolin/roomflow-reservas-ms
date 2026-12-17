# reservas-ms

[![CI](https://github.com/pedrobuzolin/roomflow-reservas-ms/actions/workflows/ci.yml/badge.svg)](https://github.com/pedrobuzolin/roomflow-reservas-ms/actions/workflows/ci.yml)

Microsserviço de reservas do [Roomflow](https://github.com/pedrobuzolin/roomflow-microsservicos), um sistema de reserva de salas. Para rodar o conjunto completo, use o repositório central.

- **Porta:** 8084
- **Banco:** PostgreSQL `roomflow_reservas`, gerenciado com Flyway
- **Stack:** Java 26, Spring Boot 4.1, Spring Data JPA, Spring Security (OAuth2 Resource Server), OpenFeign, Spring AMQP (RabbitMQ), Spring for Apache Kafka, Testcontainers e springdoc-openapi
- **Depende de:** usuarios-ms e salas-ms (chamadas HTTP síncronas) e, para publicar eventos, de RabbitMQ e Kafka (publicação em melhor esforço: se um broker estiver fora do ar, a reserva continua sendo criada)

## Documentação da API

Com o serviço no ar, o Swagger UI fica em `http://localhost:8084/swagger-ui.html` e o JSON OpenAPI em `http://localhost:8084/v3/api-docs`. As duas rotas são públicas.

Para testar rotas protegidas pelo Swagger UI, faça login em `POST /api/v1/auth/login` (usuarios-ms), copie o `accessToken`, clique em **Authorize** e cole o token, sem a palavra `Bearer`.

## Endpoints

Base: `/api/v1/reservas`

| Método | Rota | Acesso | Descrição | Resposta |
|---|---|---|---|---|
| GET | `/` | ADMIN | Lista todas as reservas (paginado) | 200, 401, 403 |
| GET | `/ativas` | ADMIN | Lista as reservas ativas (paginado) | 200, 401, 403 |
| GET | `/{id}` | ADMIN ou dono da reserva | Busca reserva por id | 200, 401, 403, 404 |
| GET | `/periodo?dataInicio=&dataFim=` | ADMIN | Reservas que cruzam o período | 200, 400, 401, 403 |
| GET | `/salas-disponiveis?dataInicio=&dataFim=` | Autenticado | Salas ativas sem reserva ativa no período (paginado) | 200, 400, 401, 503 |
| POST | `/` | ADMIN, ou USER reservando para si mesmo | Cria reserva (`salaId`, `usuarioId`, `dataInicio`, `dataFim`) e publica os eventos | 201, 400, 401, 403, 404, 409, 503 |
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
- **Eventos:** depois que a reserva é gravada e confirmada no banco, o serviço publica `ReservaCriada` e `ReservaRegistrada` (veja a próxima seção). Uma reserva que não foi salva, por exemplo por conflito de horário, não publica nada.
- **Cancelar** só é possível antes do início da reserva. Reserva já cancelada, em andamento ou encerrada devolve 409. O cancelamento ainda não publica evento.
- A reserva guarda apenas `salaId` e `usuarioId`, sem chave estrangeira, porque os dados vivem em outros bancos.
- Erros seguem o padrão `ProblemDetail` (RFC 9457).

## Eventos publicados

Este serviço é o **produtor**. Quem consome é o [notificacoes-ms](https://github.com/pedrobuzolin/roomflow-notificacoes-ms).

| Evento | Broker | Destino | Para quê |
|---|---|---|---|
| `ReservaCriada` | RabbitMQ | exchange `reservas.eventos` (tipo *topic*), chave de roteamento `reserva.criada` | Processamento imediato, como notificar o usuário |
| `ReservaRegistrada` | Kafka | tópico `reservas.registradas`, com o **id da sala como chave** | Fluxo para análises e relatórios |

Os dois são enviados como JSON. Exemplo do `ReservaRegistrada` (o `ReservaCriada` tem os mesmos campos, menos `statusReserva`):

```json
{
  "eventId": "2109f6e9-1227-42e3-b0ba-a99a39244565",
  "versao": 1,
  "ocorridoEm": "2026-12-14T10:56:28.470700230Z",
  "reservaId": 2,
  "salaId": 1,
  "usuarioId": 3,
  "dataInicio": "2026-12-15T16:15:00",
  "dataFim": "2026-12-15T17:45:00",
  "statusReserva": "ATIVA"
}
```

- **`eventId`** é um UUID novo por evento. Os consumidores o usam para ignorar duplicatas (idempotência).
- **`versao`** permite evoluir o contrato. Os consumidores ignoram campos que não conhecem, então acrescentar um campo não os derruba.
- **A chave de partição é a sala:** eventos da mesma sala caem na mesma partição do Kafka e são lidos na ordem em que foram publicados.

### Como funciona a publicação

- O evento só sai **depois** de a reserva ser gravada (`saveAndFlush`, num método sem `@Transactional`, então a transação já foi confirmada). Nenhum evento sai para uma reserva inexistente.
- A publicação é **melhor esforço**: se o RabbitMQ ou o Kafka falhar, o erro vai para o log e a reserva continua criada, com resposta 201. A consequência é que o evento daquela reserva se perde. A solução completa é o padrão *Transactional Outbox*: gravar o evento no banco na mesma transação da reserva e enviá-lo depois. Não foi implementado, para manter o projeto enxuto.
- Os timeouts são curtos (2 segundos para conectar ao RabbitMQ e para o envio ao Kafka). Sem isso, com um broker fora do ar, a criação da reserva ficaria presa por até 60 segundos.
- Este serviço declara apenas a *exchange*. A fila (`notificacoes.reserva-criada`) e o vínculo com ela são declarados pelo notificacoes-ms. **Se o notificacoes-ms nunca tiver subido, não existe fila ligada à exchange, e o RabbitMQ descarta as mensagens de `ReservaCriada`.** No Kafka isso não acontece, porque o tópico retém as mensagens até alguém lê-las.
- O tópico do Kafka é criado automaticamente pelo broker no primeiro envio (3 partições, configuradas no broker do compose do central).

## Configuração

| Variável | Descrição | Padrão |
|---|---|---|
| `DB_HOST` | Host e porta do PostgreSQL (execução fora do Docker, ex.: `localhost:5435`) | — |
| `DB_USER` / `DB_PASSWORD` | Credenciais do banco | — |
| `JWT_SECRET` | Segredo de validação, com no mínimo 32 caracteres. **Igual ao do usuarios-ms** | — |
| `USUARIOS_URL` | Endereço do usuarios-ms | `http://localhost:8082` |
| `SALAS_URL` | Endereço do salas-ms | `http://localhost:8083` |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | Endereço do RabbitMQ | `localhost` / `5672` |
| `RABBITMQ_USER` / `RABBITMQ_PASSWORD` | Credenciais do RabbitMQ (**apenas desenvolvimento**) | `roomflow` / `roomflow` |
| `KAFKA_BOOTSTRAP_SERVERS` | Endereço do Kafka | `localhost:29092` |

Timeouts das chamadas entre serviços: 2s para conexão e 3s para leitura.

Não defina `RABBITMQ_HOST` nem `KAFKA_BOOTSTRAP_SERVERS` como variáveis do sistema. O compose do repositório central já informa os endereços da rede interna (`rabbitmq` e `kafka:9092`), e um valor global quebraria a execução pela IDE, onde valem `localhost` e `localhost:29092`.

## Como rodar

### Pelo conjunto completo (recomendado)

Use o [repositório central](https://github.com/pedrobuzolin/roomflow-microsservicos). O compose dele sobe os quatro serviços, os bancos, o RabbitMQ e o Kafka já configurados.

### Pela IDE, com os brokers no Docker

Na pasta do repositório central, suba só o que o serviço precisa fora da aplicação:

```bash
docker compose up -d db-reservas rabbitmq kafka
```

Suba também o usuarios-ms e o salas-ms (pelo compose do central ou pela IDE), com o mesmo `JWT_SECRET`. Reinicie a IDE depois de definir as variáveis do sistema (ela só lê o ambiente ao abrir) e acrescente `DB_HOST=localhost:5435` na configuração de execução do serviço, porque cada serviço usa uma porta de banco diferente. Os endereços do RabbitMQ e do Kafka já têm o padrão correto para esse caso.

### Isoladamente, só com este repositório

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

O compose sobe a aplicação e o banco (porta 5435 no host) e alcança os outros serviços pelo `host.docker.internal`.

**Atenção:** o `docker-compose.yml` deste repositório **não inclui RabbitMQ nem Kafka**, e não passa os endereços deles ao container. Dentro do container, `localhost` é o próprio container, e o Kafka anuncia o endereço `localhost:29092`, que o container não alcança. Nesse modo as reservas são criadas normalmente, mas a publicação dos eventos falha e o erro aparece no log. Para ver os eventos funcionando, use o conjunto completo ou a execução pela IDE descrita acima.

## Testes

```bash
./mvnw test      # 60 testes unitários e de controller (sem Docker)
./mvnw verify    # inclui os 11 testes de integração (precisa do Docker aberto)
```

O CI no GitHub Actions roda `mvn verify` a cada push, com os testes unitários e os de integração.

Os testes unitários cobrem a entidade, o service (com os clients e o publicador de eventos simulados) e o controller, este com tokens simulados (`jwt()` do `spring-security-test`). Eles não sobem banco nem brokers.

Os testes de integração (`*IT`) usam Testcontainers, com PostgreSQL, RabbitMQ e Kafka reais:

- `ReservaSobreposicaoIT`: a *exclusion constraint* contra um PostgreSQL com as migrations do Flyway. Reservas consecutivas são aceitas, períodos que se cruzam são rejeitados e reservas canceladas não bloqueiam a sala.
- `ReservaConcorrenciaIT`: 10 requisições simultâneas pela mesma sala e período, e só uma reserva é criada. É o teste que justifica ter trocado o lock do monólito pela constraint.
- `ReservaEventosIT`: o `ReservaCriada` no RabbitMQ e o `ReservaRegistrada` no Kafka (com o id da sala como chave) chegam com o contrato esperado.

A configuração dos testes de integração fica em `src/test/resources/application-integration.properties`, então não precisam das variáveis de ambiente do sistema.

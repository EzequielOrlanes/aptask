# Cache Redis das tarefas da semana

```mermaid
sequenceDiagram
    participant F as Frontend
    participant C as TaskController
    participant R as TaskRotationService
    participant S as TaskService / WeeklyBoardService
    participant K as Redis (weeklyTasks, weeklyBoard)
    participant D as Banco (tasks, users)
    participant J as Schedulers

    F->>C: GET /tasks/weekly (ou /board)
    C->>R: rotateCurrentWeek()
    R-->>K: invalida só se a rotação gravou
    C->>S: getWeeklyTasks() / getBoard()
    S->>K: busca pela segunda-feira da semana
    alt acerto
        K-->>S: JSON do DTO
    else falta
        S->>D: findAll de tarefas e moradores
        S->>K: grava com TTL de 5 min
    end
    S-->>F: resposta

    F->>C: POST/PUT/DELETE/PATCH de tarefa, prorrogação
    C->>S: createTask, updateTask, toggleStatus...
    S->>D: grava e confirma a transação
    S-->>K: invalida os dois caches (depois do commit)
    J->>S: evaluateOverdueTasks, rotateCurrentWeek
    S-->>K: invalida os dois caches (depois do commit)
```

## Fluxo principal

1. `GET /tasks/weekly` e `GET /tasks/board` continuam chamando `rotateCurrentWeek()` antes da leitura. A rotação só invalida o cache quando de fato grava (`condition = "#result.rotated"`).
2. `getWeeklyTasks` e `getBoard` têm `@Cacheable`. A chave é a segunda-feira da semana em `America/Sao_Paulo` (`WeekKeys.weekStart`), então uma nova semana nunca reaproveita a entrada da anterior.
3. Em caso de falta, o service lê do banco e grava o DTO em JSON no Redis, com TTL de 5 minutos (`cache.weekly.ttl`).
4. Todo método de escrita (`TaskService`, `TaskRotationService.assignNewTaskForCurrentWeek`, `WeekExtensionService`) leva `@EvictWeeklyCaches`, que apaga as duas entradas. Os schedulers passam pelos mesmos services.
5. O aspecto de cache fica um nível acima do da transação (`@EnableCaching(order = LOWEST_PRECEDENCE - 1)`), então a invalidação acontece depois do commit e uma leitura concorrente não grava o dado antigo.
6. Se o Redis falhar, o `CacheErrorHandler` registra o erro e a chamada segue para o banco (timeout de 2 s). Quando a falha é ao invalidar, o dado antigo dura no máximo o TTL.

## Limites conhecidos

- A prorrogação que vence com o tempo não é uma escrita, então o quadro (`/board`) pode ficar até 5 minutos sem refletir esse vencimento.
- Mudar a presença de um morador (`PATCH /residents/{id}/presence`) não altera o JSON dessas respostas e não invalida o cache.
- `setCompletion` lê `getWeeklyTasks()` dentro da própria transação (chamada interna, sem passar pelo cache), por isso devolve o dado recém-gravado.

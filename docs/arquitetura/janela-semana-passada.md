# Janela de uma semana passada (só visualização)

O administrador autoriza, na sua tela, que o quadro mostre uma semana que já passou. É apenas uma janela de visualização: tarefas, multas, prorrogações e a rotação não mudam, então a distribuição da próxima semana continua a mesma. Sem autorização do admin, o quadro nunca sai da semana em vigor.

```mermaid
flowchart LR
    subgraph Frontend
        Panel["AdminWeekWindowPanel<br/>confirmação do admin"] --> App["App.js<br/>openWeekWindow / closeWeekWindow"]
        App --> Grid["BoardGrid<br/>foco na semana em revisão"]
    end
    App -->|"POST/DELETE /tasks/week/window"| TC["TaskController<br/>(rota só de admin)"]
    TC --> WW["WeekWindowService"]
    WW -->|valida semana| Hist[("task_rotation_history")]
    WW --> Win[("task_week_window")]
    WW -.->|"@EvictWeeklyCaches"| Cache[("Redis: weeklyBoard")]
    TC --> Board["WeeklyBoardService<br/>getBoard()"]
    Win --> Board
    Hist --> Board
    Rot["TaskRotationService<br/>(inalterada)"] -.->|não é tocada| Win
```

## Fluxo principal

1. Na área administrativa, o admin clica em "Voltar uma semana" e confirma no aviso. Sem essa confirmação nada se move.
2. `POST /tasks/week/window` (token de admin) envia a segunda-feira da semana. `WeekWindowService` só aceita uma segunda-feira anterior à semana em vigor e com registro em `task_rotation_history`.
3. A semana vai para `task_week_window` (uma linha) e o cache `weeklyBoard` é invalidado.
4. `WeeklyBoardService.getBoard()` centra as cinco semanas na semana autorizada (`position = "viewing"`, campo `viewingWeek`). A semana em vigor e a previsão da próxima continuam calculadas como antes.
5. O admin pode recuar mais, avançar ou usar "Voltar para a semana atual" (`DELETE /tasks/week/window`), que apaga a linha e devolve o quadro ao normal.
6. A edição de prazo do carrossel fica oculta enquanto há uma janela aberta, para não reabrir a semana errada.

## Migração

`V8__task_week_window.sql` cria `task_week_window`. O projeto não roda migrações sozinho: execute o SQL no Supabase **antes** do deploy do backend.

## Edição pelo card da semana (admin)

```mermaid
sequenceDiagram
    participant Card as BoardGrid (emoji ✓/✗/…)
    participant App as App.js
    participant API as TaskController
    participant Svc as TaskService / WeekWindowService
    participant DB as tasks / task_rotation_history
    Card->>App: onSetStatus(semana, tarefa, done)
    alt semana atual
        App->>API: PATCH /tasks/{id}/decision
        API->>Svc: setCompletion()
        Svc->>DB: atualiza a tarefa viva
    else semana passada
        App->>API: PATCH /tasks/week/outcome (admin)
        API->>Svc: setPastOutcome()
        Svc->>DB: atualiza is_completed no histórico
    end
    Svc-->>App: caches invalidados; quadro recarregado
```

- O emoji de status vira botão só para o admin, nas semanas atual e passadas, e só quando a tarefa ainda existe (`taskId` vem no quadro). Clicar alterna entre concluída e não concluída.
- O ✎ ao lado da data continua editando o prazo (semana atual e anterior). Fica oculto enquanto há uma semana em revisão.
- Corrigir uma semana passada não cria nem cancela multas; só muda o resultado registrado.

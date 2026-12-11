-- Execute depois da migração V7.
-- Janela de visualização: semana passada que o administrador autorizou a mostrar no quadro.
-- Uma única linha (id = 1). Não altera tarefas, multas nem a rotação.
CREATE TABLE IF NOT EXISTS task_week_window (
    id            SMALLINT PRIMARY KEY CHECK (id = 1),
    week_start    DATE NOT NULL,
    authorized_at TIMESTAMPTZ NOT NULL
);

ALTER TABLE task_week_window ENABLE ROW LEVEL SECURITY;

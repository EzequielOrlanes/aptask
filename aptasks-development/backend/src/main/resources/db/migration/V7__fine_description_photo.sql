-- Descrição e foto nas multas.
-- Rode no SQL Editor do Supabase ANTES do deploy do backend. Pode rodar de novo sem efeito.
BEGIN;

ALTER TABLE fine ADD COLUMN IF NOT EXISTS description VARCHAR(500);

-- Linhas existentes ficam TRUE (não dá para saber a origem; mantém o comportamento atual).
-- Linhas novas passam a ser FALSE por padrão.
ALTER TABLE fine ADD COLUMN IF NOT EXISTS is_automatic BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE fine ALTER COLUMN is_automatic SET DEFAULT FALSE;

-- A foto fica em tabela separada para as listagens não carregarem os bytes.
CREATE TABLE IF NOT EXISTS fine_photo (
    fine_id       UUID PRIMARY KEY REFERENCES fine(id) ON DELETE CASCADE,
    content_type  VARCHAR(50) NOT NULL CHECK (content_type IN ('image/jpeg', 'image/png', 'image/webp')),
    data          BYTEA NOT NULL CHECK (octet_length(data) <= 2097152),
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
ALTER TABLE fine_photo ENABLE ROW LEVEL SECURITY;

COMMIT;

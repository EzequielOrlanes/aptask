# Descrição e foto nas multas

```mermaid
sequenceDiagram
    actor M as Morador
    participant P as FinesPanel
    participant I as compressImage
    participant C as FineController
    participant S as FineService
    participant R as FineRepository
    participant F as tabela fine
    participant H as tabela fine_photo
    participant T as TaskService (scheduler)

    M->>P: morador, valor, descrição e foto opcional
    P->>I: redimensiona a foto (JPEG, até 1280 px)
    P->>C: POST /fines (multipart)
    C->>S: applyFine(dados, bytes)
    S->>S: valida descrição, tipo e tamanho
    S->>R: insert + insertPhoto (mesma transação)
    R->>F: description, is_automatic = false
    R->>H: bytes da foto
    P->>C: GET /fines/{id}/photo
    C->>S: findPhoto
    S->>R: findPhoto
    R->>H: lê a foto
    T->>S: applyAutomaticFine
    S->>R: insert com is_automatic = true
```

## Fluxo principal

1. O morador preenche a multa; a descrição é obrigatória e a foto, opcional.
2. O navegador converte a foto em JPEG com lado máximo de 1280 px, o que também remove o EXIF.
3. O backend valida a descrição (1 a 500 caracteres) e a foto (JPG, PNG ou WEBP pelos bytes, até 2 MB) e grava as duas na mesma transação.
4. As listagens informam apenas `hasPhoto`; a imagem é buscada em `GET /fines/{id}/photo`. Apagar a multa apaga a foto (`ON DELETE CASCADE`).
5. Multas automáticas recebem uma descrição com o nome da tarefa e `is_automatic = true`. Só elas são canceladas ao prorrogar o prazo ou reabrir uma semana.

## Banco e implantação

Rodar `V7__fine_description_photo.sql` antes do deploy do backend, e publicar o frontend em seguida. As multas anteriores à migração ficam marcadas como automáticas, pois não há como saber a origem.

## Limitação

As rotas de morador não têm autenticação: quem souber o id de uma multa consegue ver a foto.

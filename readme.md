# Laboratório Java 21 + HashiCorp Vault (Credenciais Dinâmicas)

Projeto prático para treinar o uso de um cofre de senhas (*Secrets Management*) em Java — similar ao fluxo corporativo de ferramentas como **BeyondTrust** — utilizando **HashiCorp Vault (modo dev)**, **PostgreSQL** via Docker Compose e **`HttpClient` nativo do Java 21**.

A aplicação conecta no banco de dados **sem nenhuma senha fixa no código**, solicitando um usuário temporário ao Vault, executando uma consulta e revogando o acesso imediatamente ao finalizar.

---

## Como funciona a dinâmica

Neste modelo, **o Vault e a aplicação Java** acessam o PostgreSQL, mas com papéis diferentes:

1. **O Vault** guarda a conta administrativa do Postgres (`postgres`) apenas para **criar e apagar usuários temporários**.
2. **A aplicação Java** pede uma credencial ao Vault, recebe um usuário/senha descartável (com validade de `2m`) e acessa o banco para trabalhar.
3. Ao final da execução (ou quando o tempo expira), o Vault revoga o *lease* e remove o usuário temporário do banco.

```text
1. Java  ──► Vault     : "Preciso acessar o banco appdb"
2. Vault ──► Postgres  : CREATE ROLE "v-..." (válido por 2m)
3. Vault ──► Java      : Entrega usuário e senha temporários
4. Java  ──► Postgres  : Conecta e executa SELECT current_user, now()
5. Java  ──► Vault     : "Terminei, pode revogar o lease"
6. Vault ──► Postgres  : DROP ROLE "v-..."
```

---

## Estrutura do Projeto

```text
.
├── docker-compose.yml
├── pom.xml
├── README.md
└── src/
    └── main/
        └── java/
            └── VaultDynamicDbDemo.java
```

---

## Pré-requisitos

* **Docker** e **Docker Compose**
* **Java 21+**
* **Maven** (ou uma IDE como IntelliJ IDEA / VS Code)

---

## Passo a Passo para Executar

### 1. Subir a infraestrutura (Docker)
Na raiz do projeto, execute:
```bash
docker compose up -d
```

> **Nota sobre a porta:** O PostgreSQL está mapeado para a porta **`5433`** no host (`5433:5432`) para evitar conflito com instalações locais do Postgres que já usam a `5432`. Dentro da rede Docker, o Vault continua se comunicando na porta `5432`.

O Vault sobe em modo desenvolvimento com o root token configurado como `root-token-local` no `docker-compose.yml`.

### 2. Configurar o Vault para gerar credenciais dinâmicas
Rode os três comandos abaixo para habilitar o motor de banco de dados no Vault, conectá-lo ao Postgres e criar a *role* que gera usuários temporários:

```bash
# 1. Habilita o secrets engine de banco de dados
docker exec -e VAULT_ADDR=http://127.0.0.1:8200 -e VAULT_TOKEN=root-token-local \
  vault-lab-server vault secrets enable database

# 2. Conecta o Vault ao PostgreSQL
docker exec -e VAULT_ADDR=http://127.0.0.1:8200 -e VAULT_TOKEN=root-token-local \
  vault-lab-server vault write database/config/appdb \
  plugin_name=postgresql-database-plugin \
  allowed_roles="app-readonly" \
  connection_url="postgresql://{{username}}:{{password}}@postgres:5432/appdb?sslmode=disable" \
  username="postgres" \
  password="rootpassword"

# 3. Cria a role que gera usuários temporários (TTL de 2m, máximo de 5m)
docker exec -e VAULT_ADDR=http://127.0.0.1:8200 -e VAULT_TOKEN=root-token-local \
  vault-lab-server vault write database/roles/app-readonly \
  db_name=appdb \
  creation_statements="CREATE ROLE \"{{name}}\" WITH LOGIN PASSWORD '{{password}}' VALID UNTIL '{{expiration}}'; GRANT SELECT ON ALL TABLES IN SCHEMA public TO \"{{name}}\";" \
  default_ttl="2m" \
  max_ttl="5m"
```

### 3. Rodar a aplicação Java
Pela IDE, recarregue o Maven (`pom.xml`) e execute o método `main` de `VaultDynamicDbDemo`.

Ou pelo terminal:
```bash
mvn compile exec:java -Dexec.mainClass="VaultDynamicDbDemo"
```

**Saída esperada:**
O console exibirá o usuário temporário gerado pelo Vault, o `Lease ID`, a confirmação de conexão no PostgreSQL com esse usuário e a mensagem de revogação ao final.

---

## Próximos Passos (Evoluções Planejadas)
* [ ] Substituir o `root-token-local` por autenticação via **AppRole** (`role_id` + `secret_id`), restringindo as permissões da aplicação Java.
* [ ] Adaptar a integração para **Spring Boot** ou **Quarkus**.
* [ ] Implementar renovação automática do *lease* em background antes da expiração.

---

## Limpeza
Para parar e remover os containers do laboratório:
```bash
docker compose down
```
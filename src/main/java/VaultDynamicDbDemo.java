import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

public class VaultDynamicDbDemo {

    private static final String VAULT_ADDR = "http://localhost:8200";
    private static final String VAULT_TOKEN = "root-token-local"; // Em prod, viria de AppRole/JWT/OAuth
    private static final String DB_URL = "jdbc:postgresql://localhost:5433/appdb";

    private static final HttpClient httpClient = HttpClient.newHttpClient();
    private static final ObjectMapper mapper = new ObjectMapper();

    record VaultCredential(String leaseId, String username, String password) {}

    public static void main(String[] args) throws Exception {
        // 1. Pede uma credencial temporária ao Vault (equivalente ao Checkout no BeyondTrust)
        VaultCredential cred = fetchDynamicCredentials("app-readonly");
        System.out.println("Usuário temporário gerado: " + cred.username());
        System.out.println("Lease ID: " + cred.leaseId());

        try (Connection conn = DriverManager.getConnection(DB_URL, cred.username(), cred.password());
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT current_user, now()")) {

            if (rs.next()) {
                System.out.println("Conectado no Postgres como: " + rs.getString(1));
                System.out.println("Hora no banco: " + rs.getString(2));
            }
        } finally {
            // 2. Revoga a credencial imediatamente (equivalente ao Check-in no BeyondTrust)
            revokeLease(cred.leaseId());
            System.out.println("Credencial revogada e usuário removido do banco!");
        }
    }

    private static VaultCredential fetchDynamicCredentials(String roleName) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(VAULT_ADDR + "/v1/database/creds/" + roleName))
                .header("X-Vault-Token", VAULT_TOKEN)
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new RuntimeException("Erro ao buscar credencial no Vault: " + response.body());
        }

        JsonNode root = mapper.readTree(response.body());
        String leaseId = root.get("lease_id").asText();
        String username = root.get("data").get("username").asText();
        String password = root.get("data").get("password").asText();

        return new VaultCredential(leaseId, username, password);
    }

    private static void revokeLease(String leaseId) throws Exception {
        String body = "{\"lease_id\": \"" + leaseId + "\"}";

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(VAULT_ADDR + "/v1/sys/leases/revoke"))
                .header("X-Vault-Token", VAULT_TOKEN)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 204 && response.statusCode() != 200) {
            System.err.println("Aviso ao revogar lease: " + response.body());
        }
    }
}
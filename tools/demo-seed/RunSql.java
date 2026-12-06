import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

/**
 * Runs one SQL file (or one query) against the database named in the repo's .env, by hand.
 * Only for the TEST database (demo data). Never prints connection details.
 *
 *   java -cp <postgresql.jar> tools/demo-seed/RunSql.java tools/demo-seed/seed.sql
 *   java -cp <postgresql.jar> tools/demo-seed/RunSql.java tools/demo-seed/link-owners.sql --owner1 a@example.com --owner2 b@example.com --owner3 c@example.com
 *   java -cp <postgresql.jar> tools/demo-seed/RunSql.java --query "select count(*) from kursbul.provider"
 */
public class RunSql {
    public static void main(String[] args) throws Exception {
        Map<String, String> env = readEnv(Path.of(".env"));
        String url = env.get("DB_URL");
        if (url == null) throw new IllegalStateException("DB_URL missing in .env (run from the repo root)");

        String sql;
        boolean query = false;
        if (args.length >= 2 && args[0].equals("--query")) {
            sql = args[1];
            query = true;
        } else if (args.length >= 1) {
            sql = Files.readString(Path.of(args[0]));
            // --owner1 a@x --owner2 b@x ... replace the tokens :OWNER1_EMAIL ... as quoted SQL literals.
            for (int i = 1; i + 1 < args.length; i += 2) {
                if (!args[i].matches("--owner[0-9]")) throw new IllegalArgumentException("unknown option " + args[i]);
                String token = ":OWNER" + args[i].substring("--owner".length()) + "_EMAIL";
                sql = sql.replace(token, "'" + args[i + 1].replace("'", "''") + "'");
            }
            if (sql.matches("(?s).*:OWNER[0-9]_EMAIL.*")) throw new IllegalArgumentException("this file needs --owner1 / --owner2 / --owner3 <email>");
        } else {
            throw new IllegalArgumentException("usage: RunSql <file.sql> [--owner email] | --query \"select ...\"");
        }

        try (Connection c = DriverManager.getConnection(url, env.get("DB_USERNAME"), env.get("DB_PASSWORD"));
             Statement st = c.createStatement()) {
            if (query) {
                try (ResultSet rs = st.executeQuery(sql)) {
                    ResultSetMetaData md = rs.getMetaData();
                    while (rs.next()) {
                        StringBuilder row = new StringBuilder();
                        for (int i = 1; i <= md.getColumnCount(); i++) {
                            if (i > 1) row.append(" | ");
                            row.append(md.getColumnLabel(i)).append('=').append(rs.getString(i));
                        }
                        System.out.println(row);
                    }
                }
            } else {
                st.execute(sql);
                System.out.println("OK: " + args[0]);
            }
        }
    }

    /** KEY=value lines; quotes around the value are removed. Values are never printed. */
    static Map<String, String> readEnv(Path file) throws Exception {
        Map<String, String> m = new HashMap<>();
        for (String line : Files.readAllLines(file)) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#") || !line.contains("=")) continue;
            String k = line.substring(0, line.indexOf('=')).strip();
            String v = line.substring(line.indexOf('=') + 1).strip();
            if (v.length() >= 2 && (v.startsWith("\"") && v.endsWith("\"") || v.startsWith("'") && v.endsWith("'"))) {
                v = v.substring(1, v.length() - 1);
            }
            m.put(k, v);
        }
        return m;
    }
}

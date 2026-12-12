import java.sql.*;

/** 开发库 llm_model 指向本地 mock；show/mock/restore 三种模式。 */
public class PatchModel {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:postgresql://localhost:5432/postgres";
        try (Connection c = DriverManager.getConnection(url,
                System.getenv("PGSQL_USER"), System.getenv("PGSQL_PASS"));
             Statement s = c.createStatement()) {
            if ("show".equals(args[0])) {
                try (ResultSet r = s.executeQuery(
                        "select id,base_url,api_key,model_id,coalesce(max_tokens,0) from llm_model")) {
                    while (r.next()) {
                        System.out.println("ROW|" + r.getString(1) + "|" + r.getString(2)
                                + "|" + r.getString(3) + "|" + r.getString(4) + "|" + r.getInt(5));
                    }
                }
            } else if ("mock".equals(args[0])) {
                int n = s.executeUpdate(
                        "update llm_model set base_url='http://127.0.0.1:8198/v1', api_key='dummy'");
                System.out.println("updated=" + n);
            } else if ("restore".equals(args[0])) {
                try (PreparedStatement p = c.prepareStatement(
                        "update llm_model set base_url=?, api_key=? where id=?")) {
                    p.setString(1, args[1]);
                    p.setString(2, "NULL".equals(args[2]) ? null
                            : ("EMPTY".equals(args[2]) ? "" : args[2]));
                    p.setString(3, args[3]);
                    System.out.println("restored=" + p.executeUpdate());
                }
            }
        }
    }
}

package com.ordermesh.purchases;

import com.datastax.oss.driver.api.core.CqlSession;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The ledger (system of record) and three downstream systems, each with its own storage. */
@Configuration
public class Stores {
    static HikariDataSource pool(String url, String user, String pw, int size, String schemaFile) throws Exception {
        HikariConfig c = new HikariConfig();
        c.setJdbcUrl(url); c.setUsername(user); c.setPassword(pw); c.setMaximumPoolSize(size);
        HikariDataSource ds = new HikariDataSource(c);
        String sql = new String(new ClassPathResource(schemaFile).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try (var con = ds.getConnection(); var st = con.createStatement()) { st.execute(sql); }
        return ds;
    }

    @Bean @Primary DataSource ledgerDs(@Value("${ledger.url}") String url, @Value("${ledger.user}") String u, @Value("${ledger.password}") String p) throws Exception {
        return pool(url, u, p, 16, "ledger.sql");
    }
    @Bean DataSource reportingDs(@Value("${ledger.reporting-url}") String url, @Value("${ledger.user}") String u, @Value("${ledger.password}") String p) throws Exception {
        return pool(url, u, p, 4, "reporting.sql");
    }
    @Bean DataSource taxDs(@Value("${ledger.tax-url}") String url, @Value("${ledger.user}") String u, @Value("${ledger.password}") String p) throws Exception {
        return pool(url, u, p, 4, "taxreport.sql");
    }

    @Bean @Primary JdbcTemplate ledgerDb(@Qualifier("ledgerDs") DataSource ds) { return new JdbcTemplate(ds); }
    @Bean @Primary TransactionTemplate ledgerTx(@Qualifier("ledgerDs") DataSource ds) { return new TransactionTemplate(new DataSourceTransactionManager(ds)); }
    @Bean JdbcTemplate reporting(@Qualifier("reportingDs") DataSource ds) { return new JdbcTemplate(ds); }
    @Bean TransactionTemplate reportingTx(@Qualifier("reportingDs") DataSource ds) { return new TransactionTemplate(new DataSourceTransactionManager(ds)); }
    @Bean JdbcTemplate taxDb(@Qualifier("taxDs") DataSource ds) { return new JdbcTemplate(ds); }
    @Bean TransactionTemplate taxDbTx(@Qualifier("taxDs") DataSource ds) { return new TransactionTemplate(new DataSourceTransactionManager(ds)); }

    /** Purchase history for "my purchases" screens: partitioned by account, newest first. */
    @Bean(destroyMethod = "close") CqlSession cassandra(@Value("${ledger.cassandra}") String hostPort) {
        String[] hp = hostPort.split(":");
        CqlSession boot = CqlSession.builder().addContactPoint(new InetSocketAddress(hp[0], Integer.parseInt(hp[1]))).withLocalDatacenter("datacenter1").build();
        boot.execute("CREATE KEYSPACE IF NOT EXISTS commerce WITH replication = {'class': 'SimpleStrategy', 'replication_factor': 1}");
        boot.execute("""
            CREATE TABLE IF NOT EXISTS commerce.purchases_by_account (
              account text, occurred_at timestamp, purchase_id bigint, kind text, product text, country text, currency text,
              gross_minor bigint, PRIMARY KEY ((account), occurred_at, purchase_id)) WITH CLUSTERING ORDER BY (occurred_at DESC, purchase_id DESC)""");
        boot.close();
        return CqlSession.builder().addContactPoint(new InetSocketAddress(hp[0], Integer.parseInt(hp[1])))
                .withLocalDatacenter("datacenter1").withKeyspace("commerce").build();
    }

    static Duration ms(long n) { return Duration.ofMillis(n); }
}

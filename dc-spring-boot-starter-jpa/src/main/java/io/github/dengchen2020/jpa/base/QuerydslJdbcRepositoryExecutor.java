package io.github.dengchen2020.jpa.base;

import com.querydsl.core.Tuple;
import com.querydsl.core.types.EntityPath;
import com.querydsl.core.types.Expression;
import com.querydsl.jpa.sql.JPASQLQuery;
import com.querydsl.sql.DB2Templates;
import com.querydsl.sql.H2Templates;
import com.querydsl.sql.HSQLDBTemplates;
import com.querydsl.sql.MySQLTemplates;
import com.querydsl.sql.OracleTemplates;
import com.querydsl.sql.PostgreSQLTemplates;
import com.querydsl.sql.SQLServer2012Templates;
import com.querydsl.sql.SQLTemplates;
import jakarta.persistence.EntityManager;
import org.hibernate.dialect.DB2Dialect;
import org.hibernate.dialect.H2Dialect;
import org.hibernate.dialect.HSQLDialect;
import org.hibernate.dialect.MySQLDialect;
import org.hibernate.dialect.OracleDialect;
import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.dialect.SQLServerDialect;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.jpa.repository.support.JpaEntityInformation;
import org.springframework.data.querydsl.EntityPathResolver;

/**
 * JDBC操作通用接口实现
 * @author xiaochen
 * @since 2025/12/8
 */
@NullMarked
public class QuerydslJdbcRepositoryExecutor<T> implements QuerydslJdbcRepository<T> {

    private final NativeQueryFactory queryFactory;
    private final EntityPath<T> path;

    public QuerydslJdbcRepositoryExecutor(JpaEntityInformation<T, ?> entityInformation, EntityManager entityManager, EntityPathResolver resolver) {
        this.path = resolver.createPath(entityInformation.getJavaType());
        this.queryFactory = new NativeQueryFactory(entityManager, sqlTemplates(entityManager));
    }

    /**
     * 按 Hibernate 方言推导 SQLTemplates，不创建连接
     */
    @SuppressWarnings("resource") // SessionFactory 由容器管理，不能在这里关闭
    private static SQLTemplates sqlTemplates(EntityManager entityManager) {
        var dialect = entityManager.getEntityManagerFactory()
                .unwrap(SessionFactoryImplementor.class)
                .getJdbcServices()
                .getDialect();
        return switch (dialect) {
            case PostgreSQLDialect ignored -> PostgreSQLTemplates.DEFAULT;
            case MySQLDialect ignored -> MySQLTemplates.DEFAULT;
            case OracleDialect ignored -> OracleTemplates.DEFAULT;
            case SQLServerDialect ignored -> SQLServer2012Templates.DEFAULT;
            case H2Dialect ignored -> H2Templates.DEFAULT;
            case HSQLDialect ignored -> HSQLDBTemplates.DEFAULT;
            case DB2Dialect ignored -> DB2Templates.DEFAULT;
            default -> SQLTemplates.DEFAULT;
        };
    }

    @Override
    public <R> JPASQLQuery<R> nativeSelect(Expression<R> expr) {
        return queryFactory.select(expr).from(path);
    }

    @Override
    public JPASQLQuery<Tuple> nativeSelect(Expression<?>... exprs) {
        return queryFactory.select(exprs).from(path);
    }

}

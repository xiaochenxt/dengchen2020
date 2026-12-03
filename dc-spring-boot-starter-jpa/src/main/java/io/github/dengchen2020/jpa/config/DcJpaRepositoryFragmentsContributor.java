package io.github.dengchen2020.jpa.config;

import io.github.dengchen2020.jpa.base.BaseJpaRepositoryFragmentsContributor;
import io.github.dengchen2020.jpa.base.QuerydslJpaRepositoryFragmentsContributor;
import jakarta.persistence.EntityManager;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.jpa.repository.support.JpaEntityInformation;
import org.springframework.data.jpa.repository.support.JpaRepositoryFragmentsContributor;
import org.springframework.data.querydsl.EntityPathResolver;
import org.springframework.data.repository.core.RepositoryMetadata;
import org.springframework.data.repository.core.support.RepositoryComposition;

/**
 * JPA仓库片段贡献者，运行期从容器取贡献者，AOT阶段由处理器注入
 * @author xiaochen
 */
class DcJpaRepositoryFragmentsContributor implements JpaRepositoryFragmentsContributor, BeanFactoryAware {

    static ObjectProvider<JpaRepositoryFragmentsContributor> aotJpaRepositoryFragmentsContributors;
    private JpaRepositoryFragmentsContributor delegate;

    DcJpaRepositoryFragmentsContributor() {
        if (aotJpaRepositoryFragmentsContributors == null) return;
        delegate = compose(aotJpaRepositoryFragmentsContributors);
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) throws BeansException {
        delegate = compose(beanFactory.getBeanProvider(JpaRepositoryFragmentsContributor.class));
    }

    static JpaRepositoryFragmentsContributor compose(
            ObjectProvider<JpaRepositoryFragmentsContributor> jpaRepositoryFragmentsContributors) {
        var contributor = BaseJpaRepositoryFragmentsContributor.INSTANCE
                .andThen(QuerydslJpaRepositoryFragmentsContributor.INSTANCE);
        for (var fragmentsContributor : jpaRepositoryFragmentsContributors) {
            contributor = contributor.andThen(fragmentsContributor);
        }
        return contributor.andThen(JpaRepositoryFragmentsContributor.DEFAULT);
    }

    @Override
    public RepositoryComposition.RepositoryFragments contribute(RepositoryMetadata metadata,
                                                                JpaEntityInformation<?, ?> entityInformation,
                                                                EntityManager entityManager,
                                                                EntityPathResolver resolver) {
        return delegate.contribute(metadata, entityInformation, entityManager, resolver);
    }

    @Override
    public RepositoryComposition.RepositoryFragments describe(RepositoryMetadata metadata) {
        return delegate.describe(metadata);
    }
}

package io.github.dengchen2020.jpa.config;

import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.data.jpa.repository.support.JpaRepositoryFragmentsContributor;

/**
 * 为仓库写入 AOT 入口，并把容器中的贡献者交给入口
 * @author xiaochen
 */
final class DcJpaBeanPostProcessor implements BeanDefinitionRegistryPostProcessor {

    @Override
    public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) {
        var contributor = new RootBeanDefinition(DcJpaRepositoryFragmentsContributor.class);
        for (var beanName : registry.getBeanDefinitionNames()) {
            var definition = registry.getBeanDefinition(beanName);
            if (JpaRepositoryFactoryBean.class.getName().equals(definition.getBeanClassName())
                    && !definition.getPropertyValues().contains("repositoryFragmentsContributor")) {
                definition.getPropertyValues().add("repositoryFragmentsContributor", contributor);
            }
        }
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        DcJpaRepositoryFragmentsContributor.aotJpaRepositoryFragmentsContributors = beanFactory.getBeanProvider(JpaRepositoryFragmentsContributor.class);
    }
}

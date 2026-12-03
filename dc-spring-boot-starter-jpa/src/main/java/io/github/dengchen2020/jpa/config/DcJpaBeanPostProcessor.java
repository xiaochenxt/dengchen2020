package io.github.dengchen2020.jpa.config;

import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.aot.BeanRegistrationAotContribution;
import org.springframework.beans.factory.aot.BeanRegistrationAotProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.support.RegisteredBean;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.core.Ordered;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.data.jpa.repository.support.JpaRepositoryFragmentsContributor;

/**
 * 构建期把 AOT 入口写入仓库定义，运行期给仓库工厂设置贡献者。
 * @author xiaochen
 */
final class DcJpaBeanPostProcessor
        implements BeanRegistrationAotProcessor, BeanPostProcessor, BeanFactoryAware, Ordered {

    private BeanFactory beanFactory;

    @Override
    public void setBeanFactory(BeanFactory beanFactory) throws BeansException {
        this.beanFactory = beanFactory;
    }

    @Override
    public BeanRegistrationAotContribution processAheadOfTime(RegisteredBean registeredBean) {
        if (!JpaRepositoryFactoryBean.class.isAssignableFrom(registeredBean.getBeanClass())) return null;
        var definition = registeredBean.getMergedBeanDefinition();
        if (!definition.getPropertyValues().contains("repositoryFragmentsContributor")) {
            definition.getPropertyValues().add("repositoryFragmentsContributor",
                    new RootBeanDefinition(DcJpaRepositoryFragmentsContributor.class));
        }
        DcJpaRepositoryFragmentsContributor.aotJpaRepositoryFragmentsContributors = registeredBean.getBeanFactory().getBeanProvider(JpaRepositoryFragmentsContributor.class);
        return null;
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof JpaRepositoryFactoryBean<?, ?, ?> factory
                && factory.getRepositoryFragmentsContributor() == JpaRepositoryFragmentsContributor.DEFAULT) {
            var contributor = new DcJpaRepositoryFragmentsContributor();
            contributor.setBeanFactory(beanFactory);
            factory.setRepositoryFragmentsContributor(contributor);
        }
        return bean;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}

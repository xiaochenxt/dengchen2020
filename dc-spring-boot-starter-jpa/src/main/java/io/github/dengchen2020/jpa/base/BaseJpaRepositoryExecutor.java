package io.github.dengchen2020.jpa.base;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.hibernate.LockMode;
import org.hibernate.LockOptions;
import org.hibernate.jpa.AvailableHints;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.support.JpaEntityInformation;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * BaseJpaRepository的实现
 *
 * @author xiaochen
 * @since 2024/1/19
 */
@NullMarked
@Transactional(propagation = Propagation.SUPPORTS)
public class BaseJpaRepositoryExecutor<T, ID> extends SimpleJpaRepository<T, ID> implements
        QueryJpaRepository<T, ID>, EntityManagerRepository<T> {

    private final EntityManager entityManager;
    private final JpaEntityInformation<T, ?> entityInformation;

    public BaseJpaRepositoryExecutor(JpaEntityInformation<T, ?> entityInformation, final EntityManager em) {
        super(entityInformation, em);
        this.entityManager = em;
        this.entityInformation = entityInformation;
    }

//    private Map<String, Object> getHints() { // 从未使用过@QueryHints和@EntityGraph，没有必要的使用场景，替代方案是手动setHint或者另外定义@Query方法
//        Map<String, Object> hints = new HashMap<>();
//        getQueryHints().withFetchGraphs(entityManager).forEach(hints::put);
//        CrudMethodMetadata metadata = super.getRepositoryMethodMetadata();
//        if (metadata != null) applyComment(metadata, hints::put);
//        return hints;
//    }
//
//    private void applyComment(CrudMethodMetadata metadata, BiConsumer<String, Object> consumer) {
//        if (metadata.getComment() != null && provider.getCommentHintKey() != null) {
//            consumer.accept(provider.getCommentHintKey(), provider.getCommentHintValue(metadata.getComment()));
//        }
//    }
//
//    private void applyQueryHintsForCount(Query query) {
//        CrudMethodMetadata metadata = super.getRepositoryMethodMetadata();
//        if (metadata == null) return;
//        getQueryHintsForCount().forEach(query::setHint);
//        applyComment(metadata, query::setHint);
//    }

    @Override
    public void clear() {
        entityManager.clear();
    }

    @Override
    public void detach(T entity) {
        entityManager.detach(entity);
    }

    @Nullable
    @Transactional(readOnly = true)
    @Override
    public T selectByIdForUpdate(ID id) {
        return entityManager.find(getDomainClass(), id, LockModeType.PESSIMISTIC_WRITE);
    }

    @Transactional(readOnly = true)
    @Override
    public Optional<T> findByIdForUpdate(ID id) {
        return Optional.ofNullable(selectByIdForUpdate(id));
    }

    @Transactional(readOnly = true)
    @Override
    public @Nullable T selectByIdForUpdateNowait(ID id) {
        return entityManager.find(getDomainClass(), id, LockModeType.PESSIMISTIC_WRITE, Map.of(AvailableHints.HINT_SPEC_LOCK_TIMEOUT, LockOptions.NO_WAIT));
    }

    @Transactional(readOnly = true)
    @Override
    public Optional<T> findByIdForUpdateNowait(ID id) {
        return Optional.ofNullable(selectByIdForUpdateNowait(id));
    }

    @Nullable
    @Override
    public T selectById(ID id) {
        var metadata = super.getRepositoryMethodMetadata();
        if (metadata == null || metadata.getLockModeType() == null) {
            return entityManager.find(getDomainClass(), id);
        }
        return entityManager.find(getDomainClass(), id, metadata.getLockModeType());
    }

    @Transactional(readOnly = true)
    @Override
    public @Nullable T selectByIdForShare(ID id) {
        return entityManager.find(getDomainClass(), id, LockModeType.PESSIMISTIC_READ);
    }

    @Transactional(readOnly = true)
    @Override
    public Optional<T> findByIdForShare(ID id) {
        return Optional.ofNullable(selectByIdForShare(id));
    }

    @Transactional(readOnly = true)
    @Override
    public @Nullable T selectByIdForShareNowait(ID id) {
        return entityManager.find(getDomainClass(), id, LockModeType.PESSIMISTIC_READ, Map.of(AvailableHints.HINT_SPEC_LOCK_TIMEOUT, LockOptions.NO_WAIT));
    }

    @Transactional(readOnly = true)
    @Override
    public Optional<T> findByIdForShareNowait(ID id) {
        return Optional.ofNullable(selectByIdForShareNowait(id));
    }

    @Transactional(readOnly = true)
    @Override
    public List<T> selectInIdsForUpdateSkipLocked(Iterable<ID> ids) {
        var selectInIdsForUpdateSkipLockedQueryString = "select e from " + entityInformation.getEntityName() + " e where id(e) in ?1";
        var query = entityManager.createQuery(selectInIdsForUpdateSkipLockedQueryString, getDomainClass());
        return query.setParameter(1, ids)
                .setHint(AvailableHints.HINT_NATIVE_LOCK_MODE, LockMode.UPGRADE_SKIPLOCKED).getResultList();
    }

    @Transactional(readOnly = true)
    @Override
    public List<T> selectInIdsForUpdateSkipLocked(ID... ids) {
        return selectInIdsForUpdateSkipLocked(Arrays.asList(ids));
    }

    @Override
    public void deleteAll() {
        throw new UnsupportedOperationException("不支持无条件的全量删除且该方法执行效率低");
    }

    @Override
    public void deleteAllInBatch() {
        throw new UnsupportedOperationException("不支持无条件的全量删除，请自行实现");
    }

}

package io.github.dengchen2020.core.utils;

/**
 * 允许抛出受检异常的 {@link Runnable}，异常原样抛出，不做包装
 * @author xiaochen
 * @since 2026/12/8
 */
@FunctionalInterface
public interface RunnableOp {
    void run() throws Exception;
}

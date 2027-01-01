package io.github.dengchen2020.core.utils;

/**
 * 错误处理工具
 * @author xiaochen
 * @since 2026/12/8
 */
public final class Errors {

    private Errors() {}

    /**
     * 受检异常原样抛出，不做包装
     * @param runnable {@link io.github.dengchen2020.core.utils.RunnableOp}
     */
    public static void sneakyRun(RunnableOp runnable) {
        try {
            runnable.run();
        } catch (Throwable t) {
            throw sneakyThrow(t);
        }
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> RuntimeException sneakyThrow(Throwable t) throws E {
        throw (E) t;
    }

}

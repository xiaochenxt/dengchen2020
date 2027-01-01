package io.github.dengchen2020.core.security.principal;

/**
 * 匿名用户认证信息
 *
 * @author xiaochen
 * @since 2025/2/25
 */
record AnonymousAuthentication(String name) implements Authentication {

    static final AnonymousAuthentication INSTANCE = new AnonymousAuthentication(null);

    public AnonymousAuthentication(String name) {
        this.name = name == null ? "anonymousUser" : name;
    }

    @Override
    public String userId() {
        return null;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public boolean anonymous() {
        return true;
    }
}

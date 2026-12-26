package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.utils.RestClientUtils;
import org.junit.jupiter.api.Test;
import org.springframework.asm.ClassReader;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 调用点样例仅供字节码扫描，不直接执行。 */
@SuppressWarnings("unused")
public class RestClientAotTest {

    @Test
    void requestAndResponseBodiesResolveTypes() throws Exception {
        var calls = scan(ValidCalls.class);
        assertEquals(6, calls.size());
        assertEquals(Set.of(Source.class, Target.class), resolve(calls));
    }

    @Test
    void jdkAndNodeBodiesAreIgnored() throws Exception {
        var calls = scan(JdkCalls.class);
        assertEquals(4, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void localVariablesAreTracked() throws Exception {
        var calls = scan(LocalCalls.class);
        assertEquals(2, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void localMapBodiesAreIgnored() throws Exception {
        var calls = scan(LocalMapCalls.class);
        assertEquals(1, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void literalBodiesAreIgnored() throws Exception {
        var calls = scan(LiteralBodyCalls.class);
        assertEquals(3, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void formBodiesAreIgnored() throws Exception {
        var calls = scan(FormBodyCalls.class);
        assertEquals(2, calls.size());
        assertTrue(resolve(calls).isEmpty());
    }

    @Test
    void exchangeBodyToResolvesTypes() throws Exception {
        var calls = scan(ExchangeCalls.class);
        assertEquals(2, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void tryBlockBodiesAreResolved() throws Exception {
        var calls = scan(TryBodyCalls.class);
        assertEquals(1, calls.size());
        assertEquals(Set.of(Target.class), resolve(calls));
    }

    @Test
    void bodyAssignedInBranchFailsFast() throws Exception {
        var calls = scan(BranchAssignedBody.class);
        assertEquals(1, calls.size());
        var error = assertThrows(IllegalStateException.class, () -> resolve(calls));
        assertTrue(error.getMessage().contains("RestClient AOT 校验失败"), error.getMessage());
    }

    @Test
    void objectResponseBodiesFailFast() throws Exception {
        var calls = scan(ObjectResponse.class);
        assertEquals(1, calls.size());
        var error = assertThrows(IllegalStateException.class, () -> resolve(calls));
        assertTrue(error.getMessage().contains("java.lang.Object"), error.getMessage());
    }

    @Test
    void dynamicArgumentsFailFast() throws Exception {
        for (var type : List.of(InterfaceBody.class, StoredClass.class)) {
            var calls = scan(type);
            assertEquals(1, calls.size(), type.getSimpleName());
            var error = assertThrows(IllegalStateException.class, () -> resolve(calls), type.getSimpleName());
            assertTrue(error.getMessage().contains("RestClient AOT 校验失败"), error.getMessage());
        }
    }

    @Test
    void skipsWhenRestClientIsAbsent() {
        var loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("org.springframework.web.client.RestClient")) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }
        };
        var factory = new DefaultListableBeanFactory();
        factory.setBeanClassLoader(loader);
        factory.registerSingleton("application", new Application());
        assertNull(new RestClientAotProcessor().processAheadOfTime(factory));
    }

    private static Set<Class<?>> resolve(List<BindingCallScanner.CallSite> calls) {
        return BindingResolver.resolve(calls, RestClientAotTest.class.getClassLoader(), RestClientAotProcessor.LABEL);
    }

    private static List<BindingCallScanner.CallSite> scan(Class<?> type) throws IOException {
        try (var in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            var calls = new ArrayList<BindingCallScanner.CallSite>();
            BindingCallScanner.scanClass(new ClassReader(Objects.requireNonNull(in)), calls,
                    RestClientAotProcessor.OWNER_RULES);
            return calls;
        }
    }

    public static class Source {
        public String name;
    }

    public static class Target {
        public String name;
    }

    public interface Named {}

    @SpringBootConfiguration
    public static class Application {}

    public static class ValidCalls {
        public void call(Source source, List<Source> sources) {
            RestClientUtils.post().uri("/x").body(source);
            RestClientUtils.post().uri("/x").body(sources, new ParameterizedTypeReference<List<Source>>() {});
            RestClientUtils.post().uri("/x").retrieve().body(Target.class);
            RestClientUtils.post().uri("/x").retrieve().body(new ParameterizedTypeReference<Target>() {});
            RestClientUtils.post().uri("/x").retrieve().requiredBody(Target.class);
            RestClientUtils.post().uri("/x").retrieve().requiredBody(new ParameterizedTypeReference<List<Target>>() {});
        }
    }

    public static class JdkCalls {
        public void call(Map<String, Object> map, JsonNode node, String text) {
            RestClientUtils.post().uri("/x").body(map);
            RestClientUtils.post().uri("/x").body(node);
            RestClientUtils.post().uri("/x").retrieve().body(String.class);
            RestClientUtils.post().uri("/x").retrieve().requiredBody(JsonNode.class);
        }
    }

    public static class LocalCalls {
        public void call() {
            var type = Target.class;
            RestClientUtils.post().uri("/x").retrieve().body(type);
            RestClientUtils.post().uri("/x").retrieve().requiredBody(type);
        }
    }

    public static class LocalMapCalls {
        public void auth(Map<String, String> params) {
            if (params.isEmpty()) return;
            var p = new HashMap<String, String>();
            p.put("a", "b");
            RestClientUtils.post().uri("/x").contentType(MediaType.APPLICATION_JSON).body(p);
        }
    }

    public static class BranchAssignedBody {
        public void call(Source source, boolean flag) {
            var body = source;
            if (flag) body = new Source();
            RestClientUtils.post().uri("/x").body(body);
        }
    }

    public static class ObjectResponse {
        public void call() {
            RestClientUtils.post().uri("/x").retrieve().body(Object.class);
        }
    }

    public static class LiteralBodyCalls {
        public void call() {
            RestClientUtils.post().uri("/x").body("{}");
            RestClientUtils.post().uri("/x").body(123);
            RestClientUtils.post().uri("/x").body(true);
        }
    }

    public static class TryBodyCalls {
        public void call() {
            try {
                RestClientUtils.post().uri("/x")
                        .retrieve().requiredBody(new ParameterizedTypeReference<List<Target>>() {});
            } catch (Exception _) {
            }
        }
    }

    public static class ExchangeCalls {
        public void call() {
            RestClientUtils.get().uri("/x").exchange((_, response) -> response.bodyTo(Target.class));
            RestClientUtils.get().uri("/x").exchange((_, response) ->
                    response.bodyTo(new ParameterizedTypeReference<List<Target>>() {}));
        }
    }

    public static class FormBodyCalls {
        public void call(MultiValueMap<String, Object> form) {
            var p = new LinkedMultiValueMap<String, Object>();
            p.add("a", 1);
            RestClientUtils.post().uri("/x").body(form);
            RestClientUtils.post().uri("/x").body(p);
        }
    }

    public static class InterfaceBody {
        public void call(Named named) {
            RestClientUtils.post().uri("/x").body(named);
        }
    }

    public static class StoredClass {
        public void call(Class<Target> type) {
            RestClientUtils.post().uri("/x").retrieve().body(type);
        }
    }
}

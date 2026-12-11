package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.aot.utils.AotUtils;
import io.github.dengchen2020.core.security.principal.SimpleUserAuthentication;
import io.github.dengchen2020.core.validation.*;
import org.springframework.aot.hint.*;

import java.util.Collections;
import java.util.List;

/**
 * @author xiaochen
 * @since 2025/5/23
 */
class CoreRuntimeHintsRegistrar implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        AotUtils aotUtils = AotUtils.newInstance(hints, classLoader);
        var reflection = hints.reflection();
        aotUtils.registerReflection(SimpleUserAuthentication.class);
        reflection.registerType(SimpleUserAuthentication.class, builder -> builder.onReachableType(SimpleUserAuthentication.class));
        if (aotUtils.isPresent("jakarta.validation.ConstraintValidator")) {
            aotUtils.registerPattern(TypeReference.of("jakarta.validation.ConstraintValidator"),"ValidationMessages.properties","ValidationMessages*.properties");
            hints.reflection().registerTypes(TypeReference.listOf(AllowedValuesValidator.class, AllowedValuesArrayValidator.class, AllowedValuesCollectionValidator.class),
                    builder -> builder.onReachableType(AllowedValues.class).
                    withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
            hints.reflection().registerType(JsonObjectOrArrayValidator.class, builder -> builder.onReachableType(JsonObjectOrArray.class)
                    .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
            hints.reflection().registerType(JsonObjectValidator.class, builder -> builder.onReachableType(JsonObject.class)
                    .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
            hints.reflection().registerType(JsonArrayValidator.class, builder -> builder.onReachableType(JsonArray.class)
                    .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
            hints.reflection().registerType(NotEmptyAllowNullValidatorForString.class, builder -> builder.onReachableType(NotEmptyAllowNull.class)
                    .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
            hints.reflection().registerType(NotEmptyValidatorForCollection.class, builder -> builder.onReachableType(NotEmptyCollection.class)
                    .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
            hints.reflection().registerType(NotEmptyValidatorForCollectionString.class, builder -> builder.onReachableType(NotEmptyCollection.class)
                    .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
        }
        var rawReflectionHints = aotUtils.getRawReflectionHints();
        if (rawReflectionHints != null) {
            var removeList = List.of("org.springframework.http.client.SimpleClientHttpRequestFactory");
            removeList.forEach(c -> rawReflectionHints.remove(TypeReference.of(c)));
        }
    }

}

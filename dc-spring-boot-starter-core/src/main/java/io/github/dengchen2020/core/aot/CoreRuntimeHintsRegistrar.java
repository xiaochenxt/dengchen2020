package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.aot.utils.AotUtils;
import io.github.dengchen2020.core.validation.*;
import org.springframework.aot.hint.ExecutableMode;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.TypeReference;

import java.util.Collections;

/**
 * @author xiaochen
 * @since 2025/5/23
 */
class CoreRuntimeHintsRegistrar implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        AotUtils aotUtils = AotUtils.newInstance(hints, classLoader);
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
    }

}

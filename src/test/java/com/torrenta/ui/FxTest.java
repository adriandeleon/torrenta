package com.torrenta.ui;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * A test class that boots the JavaFX toolkit ({@link FxToolkit}) and carries the {@value #TAG} tag,
 * so the pure suite runs alone with {@code ./mvnw test -DexcludedGroups=fx} (QUAL-06, Pauta 6.2.0).
 * Every toolkit test is one of these; {@code FxTestTagTest} fails on one that is not.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Tag(FxTest.TAG)
@ExtendWith(FxToolkit.class)
public @interface FxTest {

    String TAG = "fx";
}

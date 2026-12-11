package dev.eryos.saoautofarm.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marca un campo de {@link ModConfig} como editable desde el menú de ajustes ({@code ui/ConfigScreen}). El menú se
 * genera a partir de estas anotaciones: un ajuste nuevo sólo necesita anotarse para aparecer.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Setting {
	/** Categoría (sección del menú). */
	String category();

	/** Nombre corto que se muestra. */
	String label();

	/** Explicación (se muestra al pasar el ratón). */
	String description() default "";

	/** Valor mínimo admitido (números y cada elemento de las listas de números). */
	double min() default -Double.MAX_VALUE;

	/** Valor máximo admitido (números y cada elemento de las listas de números). */
	double max() default Double.MAX_VALUE;

	/** Listas: número exacto de elementos (0 = cualquiera, al menos uno). */
	int listSize() default 0;

	/** El valor se lee al conectar al servidor: el cambio se aplica al volver a entrar. */
	boolean appliesOnRejoin() default false;
}

package com.takumi.repo.jdbc;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** Prints every SQL constant in {@link Sql} as NAME, a tab, and the statement with newlines as spaces. Used by tools/verify_sql.py. */
public final class SqlDump {

    public static void main(String[] args) throws Exception {
        for (Field field : Sql.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class
                    && !Modifier.isPrivate(field.getModifiers())) {
                field.setAccessible(true);
                System.out.println(field.getName() + "\t" + ((String) field.get(null)).replaceAll("\\s+", " ").trim());
            }
        }
    }
}

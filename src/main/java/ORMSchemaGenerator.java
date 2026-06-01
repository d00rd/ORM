import java.lang.reflect.*;
import java.util.*;

public class ORMSchemaGenerator {

    public String generateSchema(Class<?>... entityClasses) {
        StringBuilder sql = new StringBuilder();

        for (Class<?> clazz : entityClasses) {
            if (clazz.isAnnotationPresent(Entity.class)) {
                sql.append(generateTable(clazz)).append("\n");
            }
        }

        for (Class<?> clazz : entityClasses) {
            sql.append(generateManyToManyTables(clazz)).append("\n");
        }

        return sql.toString();
    }

    private String generateTable(Class<?> clazz) {
        StringBuilder sql = new StringBuilder();

        sql.append("CREATE TABLE IF NOT EXISTS ")
                .append(clazz.getSimpleName())
                .append(" (\n");

        List<String> columns = new ArrayList<>();

        for (Field field : getAllFields(clazz)) {
            field.setAccessible(true);

            if (field.isAnnotationPresent(OneToMany.class)) {
                continue;
            }

            if (field.isAnnotationPresent(ManyToMany.class)) {
                continue;
            }

            if (field.isAnnotationPresent(ManyToOne.class)) {
                String columnName = field.getName() + "_id";
                columns.add("    " + columnName + " INTEGER");
                columns.add("    FOREIGN KEY (" + columnName + ") REFERENCES "
                        + field.getType().getSimpleName() + "(id)");
                continue;
            }

            String column = "    " + field.getName() + " " + mapType(field.getType());

            if(field.isAnnotationPresent(Id.class)) {

                if(field.isAnnotationPresent(GeneratedValue.class)) {
                    columns.add("id INTEGER AUTO_INCREMENT PRIMARY KEY");
                }
                else {
                    columns.add("id INTEGER PRIMARY KEY");
                }

                continue;
            }

            columns.add(column);
        }

        Class<?> parent = clazz.getSuperclass();

        if (parent != null && parent.isAnnotationPresent(Entity.class)) {
            columns.add("    FOREIGN KEY (id) REFERENCES " + parent.getSimpleName() + "(id)");
        }

        sql.append(String.join(",\n", columns));
        sql.append("\n);");

        return sql.toString();
    }

    private String generateManyToManyTables(Class<?> clazz) {
        StringBuilder sql = new StringBuilder();

        for (Field field : clazz.getDeclaredFields()) {
            if (!field.isAnnotationPresent(ManyToMany.class)) {
                continue;
            }

            Class<?> targetClass = getGenericListType(field);

            String tableName = clazz.getSimpleName() + "_" + targetClass.getSimpleName();

            String leftColumn = clazz.getSimpleName().toLowerCase() + "_id";
            String rightColumn = targetClass.getSimpleName().toLowerCase() + "_id";

            sql.append("CREATE TABLE IF NOT EXISTS ")
                    .append(tableName)
                    .append(" (\n")
                    .append("    ").append(leftColumn).append(" INTEGER,\n")
                    .append("    ").append(rightColumn).append(" INTEGER,\n")
                    .append("    PRIMARY KEY (").append(leftColumn).append(", ").append(rightColumn).append("),\n")
                    .append("    FOREIGN KEY (").append(leftColumn).append(") REFERENCES ")
                    .append(clazz.getSimpleName()).append("(id),\n")
                    .append("    FOREIGN KEY (").append(rightColumn).append(") REFERENCES ")
                    .append(targetClass.getSimpleName()).append("(id)\n")
                    .append(");\n");
        }

        return sql.toString();
    }

    private String mapType(Class<?> type) {
        if (type == String.class) return "VARCHAR(255)";
        if (type == int.class || type == Integer.class) return "INTEGER";
        if (type == long.class || type == Long.class) return "BIGINT";
        if (type == double.class || type == Double.class) return "DOUBLE";
        if (type == boolean.class || type == Boolean.class) return "BOOLEAN";

        return "VARCHAR(255)";
    }

    public static List<Field> getAllFields(Class<?> clazz) {
        List<Field> fields = new ArrayList<>();

        while (clazz != null && clazz != Object.class) {
            fields.addAll(Arrays.asList(clazz.getDeclaredFields()));
            clazz = clazz.getSuperclass();
        }

        return fields;
    }

    public static Class<?> getGenericListType(Field field) {
        ParameterizedType type = (ParameterizedType) field.getGenericType();
        return (Class<?>) type.getActualTypeArguments()[0];
    }
}
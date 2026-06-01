import java.lang.reflect.*;
import java.sql.*;
import java.util.*;

public class EntityManager {

    private final Connection connection;

    private final Set<Integer> savingObjects = new HashSet<>();
    private final Map<String, Object> loadedObjects = new HashMap<>();

    public EntityManager(Connection connection) {
        this.connection = connection;
    }

    public void createSchema(Class<?>... classes) throws SQLException {
        ORMSchemaGenerator generator = new ORMSchemaGenerator();
        String schema = generator.generateSchema(classes);

        Statement statement = connection.createStatement();

        for (String sql : schema.split(";")) {
            if (!sql.trim().isEmpty()) {
                statement.execute(sql);
            }
        }

        statement.close();
    }

    public void save(Object object) throws Exception {
        if (object == null) {
            return;
        }

        Class<?> clazz = object.getClass();

        if (!clazz.isAnnotationPresent(Entity.class)) {
            throw new RuntimeException("Class is not an entity: " + clazz.getSimpleName());
        }

        int objectKey = System.identityHashCode(object);

        if (savingObjects.contains(objectKey)) {
            return;
        }

        savingObjects.add(objectKey);

        saveManyToOneObjects(object);
        saveParentIfNeeded(object);
        insertObject(object);
        saveOneToManyObjects(object);
        saveManyToManyObjects(object);
    }

    public <T> T find(Class<T> clazz, Object id) throws Exception {
        if (!clazz.isAnnotationPresent(Entity.class)) {
            throw new RuntimeException("Class is not an entity: " + clazz.getSimpleName());
        }

        String objectKey = clazz.getSimpleName() + "#" + id;

        if (loadedObjects.containsKey(objectKey)) {
            return clazz.cast(loadedObjects.get(objectKey));
        }

        String sql = "SELECT * FROM " + clazz.getSimpleName() + " WHERE id = ?";

        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setObject(1, id);

        ResultSet resultSet = statement.executeQuery();

        if (!resultSet.next()) {
            resultSet.close();
            statement.close();
            return null;
        }

        T object = clazz.getDeclaredConstructor().newInstance();

        loadedObjects.put(objectKey, object);

        loadObjectFields(object, clazz, resultSet);

        resultSet.close();
        statement.close();

        return object;
    }

    private void loadObjectFields(Object object, Class<?> clazz, ResultSet resultSet) throws Exception {

        // If this is a subclass entity, first copy id from child table result into inherited @Id field
        Class<?> parentClass = clazz.getSuperclass();

        if (parentClass != null && parentClass.isAnnotationPresent(Entity.class)) {
            Field idField = getIdField(clazz);
            idField.setAccessible(true);
            idField.set(object, resultSet.getObject("id"));
        }

        // Now parent fields can be loaded using the inherited id
        loadParentFieldsIfNeeded(object, clazz);

        for (Field field : clazz.getDeclaredFields()) {
            field.setAccessible(true);

            if (field.isAnnotationPresent(OneToMany.class)) {
                loadOneToMany(object, field);
                continue;
            }

            if (field.isAnnotationPresent(ManyToMany.class)) {
                loadManyToMany(object, field);
                continue;
            }

            if (field.isAnnotationPresent(ManyToOne.class)) {
                Object foreignKey = resultSet.getObject(field.getName() + "_id");

                if (foreignKey != null) {
                    Object relatedObject = find(field.getType(), foreignKey);
                    field.set(object, relatedObject);
                }

                continue;
            }

            Object value = resultSet.getObject(field.getName());
            field.set(object, value);
        }
    }

    private Field getIdField(Class<?> clazz) {
        for (Field field : getAllFields(clazz)) {
            if (field.isAnnotationPresent(Id.class)) {
                return field;
            }
        }

        throw new RuntimeException("No @Id field found in " + clazz.getSimpleName());
    }

    private void loadParentFieldsIfNeeded(Object object, Class<?> childClass) throws Exception {
        Class<?> parentClass = childClass.getSuperclass();

        if (parentClass == null || !parentClass.isAnnotationPresent(Entity.class)) {
            return;
        }

        Object id = getIdValue(object);

        String sql = "SELECT * FROM " + parentClass.getSimpleName() + " WHERE id = ?";

        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setObject(1, id);

        ResultSet resultSet = statement.executeQuery();

        if (resultSet.next()) {
            for (Field field : parentClass.getDeclaredFields()) {
                field.setAccessible(true);

                if (field.isAnnotationPresent(OneToMany.class)) {
                    loadOneToMany(object, field);
                    continue;
                }

                if (field.isAnnotationPresent(ManyToMany.class)) {
                    loadManyToMany(object, field);
                    continue;
                }

                if (field.isAnnotationPresent(ManyToOne.class)) {
                    Object foreignKey = resultSet.getObject(field.getName() + "_id");

                    if (foreignKey != null) {
                        Object relatedObject = find(field.getType(), foreignKey);
                        field.set(object, relatedObject);
                    }

                    continue;
                }

                Object value = resultSet.getObject(field.getName());
                field.set(object, value);
            }
        }

        resultSet.close();
        statement.close();
    }

    private void saveParentIfNeeded(Object object) throws Exception {
        Class<?> childClass = object.getClass();
        Class<?> parentClass = childClass.getSuperclass();

        if (parentClass == null || !parentClass.isAnnotationPresent(Entity.class)) {
            return;
        }

        insertObjectAsClass(object, parentClass);
    }

    private void saveManyToOneObjects(Object object) throws Exception {
        for (Field field : getAllFields(object.getClass())) {
            if (!field.isAnnotationPresent(ManyToOne.class)) {
                continue;
            }

            field.setAccessible(true);

            Object relatedObject = field.get(object);

            if (relatedObject != null) {
                save(relatedObject);
            }
        }
    }

    private void saveOneToManyObjects(Object object) throws Exception {
        for (Field field : getAllFields(object.getClass())) {
            if (!field.isAnnotationPresent(OneToMany.class)) {
                continue;
            }

            field.setAccessible(true);

            Collection<?> children = (Collection<?>) field.get(object);

            if (children == null) {
                continue;
            }

            OneToMany oneToMany = field.getAnnotation(OneToMany.class);
            String mappedBy = oneToMany.mappedBy();

            for (Object child : children) {
                if (mappedBy != null && !mappedBy.isBlank()) {
                    Field childParentField = getField(child.getClass(), mappedBy);
                    childParentField.setAccessible(true);
                    childParentField.set(child, object);
                }

                save(child);
            }
        }
    }

    private void saveManyToManyObjects(Object object) throws Exception {
        Class<?> clazz = object.getClass();
        Object leftId = getIdValue(object);

        for (Field field : getAllFields(clazz)) {
            if (!field.isAnnotationPresent(ManyToMany.class)) {
                continue;
            }

            field.setAccessible(true);

            Collection<?> relatedObjects = (Collection<?>) field.get(object);

            if (relatedObjects == null) {
                continue;
            }

            Class<?> targetClass = getGenericListType(field);

            String tableName = clazz.getSimpleName() + "_" + targetClass.getSimpleName();
            String leftColumn = clazz.getSimpleName().toLowerCase() + "_id";
            String rightColumn = targetClass.getSimpleName().toLowerCase() + "_id";

            for (Object related : relatedObjects) {
                save(related);

                Object rightId = getIdValue(related);

                String sql = "MERGE INTO " + tableName
                        + " (" + leftColumn + ", " + rightColumn + ") VALUES (?, ?)";

                PreparedStatement statement = connection.prepareStatement(sql);
                statement.setObject(1, leftId);
                statement.setObject(2, rightId);
                statement.executeUpdate();
                statement.close();
            }
        }
    }

    private void insertObject(Object object) throws Exception {
        insertObjectAsClass(object, object.getClass());
    }

    private void insertObjectAsClass(Object object, Class<?> tableClass) throws Exception {
        List<String> columns = new ArrayList<>();
        List<Object> values = new ArrayList<>();

        Field generatedIdField = null;

        for (Field field : tableClass.getDeclaredFields()) {
            field.setAccessible(true);

            if (field.isAnnotationPresent(OneToMany.class)) {
                continue;
            }

            if (field.isAnnotationPresent(ManyToMany.class)) {
                continue;
            }

            if (field.isAnnotationPresent(Id.class)
                    && field.isAnnotationPresent(GeneratedValue.class)) {

                generatedIdField = field;

                Object currentId = field.get(object);

                if (currentId != null) {
                    columns.add(field.getName());
                    values.add(currentId);
                }

                continue;
            }

            if (field.isAnnotationPresent(Id.class)) {
                columns.add(field.getName());
                values.add(field.get(object));
                continue;
            }

            if (field.isAnnotationPresent(ManyToOne.class)) {
                Object relatedObject = field.get(object);

                if (relatedObject != null) {
                    columns.add(field.getName() + "_id");
                    values.add(getIdValue(relatedObject));
                }

                continue;
            }

            columns.add(field.getName());
            values.add(field.get(object));
        }

        Class<?> parentClass = tableClass.getSuperclass();

        if (parentClass != null && parentClass.isAnnotationPresent(Entity.class)) {
            Object inheritedId = getIdValue(object);

            if (!columns.contains("id")) {
                columns.add("id");
                values.add(inheritedId);
            }
        }

        String placeholders = "?,".repeat(values.size()).replaceAll(",$", "");

        String sql = "INSERT INTO " + tableClass.getSimpleName()
                + " (" + String.join(", ", columns) + ") VALUES ("
                + placeholders + ")";

        PreparedStatement statement = connection.prepareStatement(
                sql,
                Statement.RETURN_GENERATED_KEYS
        );

        for (int i = 0; i < values.size(); i++) {
            statement.setObject(i + 1, values.get(i));
        }

        statement.executeUpdate();

        if (generatedIdField != null) {
            ResultSet keys = statement.getGeneratedKeys();

            if (keys.next()) {
                generatedIdField.setAccessible(true);
                generatedIdField.set(object, keys.getInt(1));
            }

            keys.close();
        }

        statement.close();
    }

    private void loadOneToMany(Object parentObject, Field collectionField) throws Exception {
        OneToMany oneToMany = collectionField.getAnnotation(OneToMany.class);

        String mappedBy = oneToMany.mappedBy();

        if (mappedBy == null || mappedBy.isBlank()) {
            collectionField.set(parentObject, new ArrayList<>());
            return;
        }

        Object parentId = getIdValue(parentObject);

        Class<?> childClass = getGenericListType(collectionField);

        String sql = "SELECT id FROM " + childClass.getSimpleName()
                + " WHERE " + mappedBy + "_id = ?";

        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setObject(1, parentId);

        ResultSet resultSet = statement.executeQuery();

        List<Object> children = new ArrayList<>();

        while (resultSet.next()) {
            Object childId = resultSet.getObject("id");
            Object child = find(childClass, childId);
            children.add(child);
        }

        collectionField.setAccessible(true);
        collectionField.set(parentObject, children);

        resultSet.close();
        statement.close();
    }

    private void loadManyToMany(Object object, Field collectionField) throws Exception {
        Object leftId = getIdValue(object);

        Class<?> sourceClass = object.getClass();
        Class<?> targetClass = getGenericListType(collectionField);

        String tableName = sourceClass.getSimpleName() + "_" + targetClass.getSimpleName();
        String leftColumn = sourceClass.getSimpleName().toLowerCase() + "_id";
        String rightColumn = targetClass.getSimpleName().toLowerCase() + "_id";

        String sql = "SELECT " + rightColumn + " FROM " + tableName
                + " WHERE " + leftColumn + " = ?";

        PreparedStatement statement = connection.prepareStatement(sql);
        statement.setObject(1, leftId);

        ResultSet resultSet = statement.executeQuery();

        List<Object> relatedObjects = new ArrayList<>();

        while (resultSet.next()) {
            Object rightId = resultSet.getObject(rightColumn);
            Object relatedObject = find(targetClass, rightId);
            relatedObjects.add(relatedObject);
        }

        collectionField.setAccessible(true);
        collectionField.set(object, relatedObjects);

        resultSet.close();
        statement.close();
    }

    private Object getIdValue(Object object) throws Exception {
        for (Field field : getAllFields(object.getClass())) {
            if (field.isAnnotationPresent(Id.class)) {
                field.setAccessible(true);
                return field.get(object);
            }
        }

        throw new RuntimeException("No @Id field found in " + object.getClass().getSimpleName());
    }

    private Field getField(Class<?> clazz, String fieldName) throws NoSuchFieldException {
        Class<?> current = clazz;

        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField(fieldName);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }

        throw new NoSuchFieldException(fieldName);
    }

    private List<Field> getAllFields(Class<?> clazz) {
        List<Field> fields = new ArrayList<>();

        while (clazz != null && clazz != Object.class) {
            fields.addAll(Arrays.asList(clazz.getDeclaredFields()));
            clazz = clazz.getSuperclass();
        }

        return fields;
    }

    private Class<?> getGenericListType(Field field) {
        ParameterizedType type = (ParameterizedType) field.getGenericType();
        return (Class<?>) type.getActualTypeArguments()[0];
    }
}
package keiyoushi.annotation

/**
 * Host stub for the Keiyoushi extensions-lib annotation marking APIs that only
 * exist in specific host apps. Extensions compiled against it carry the
 * annotation in bytecode; without a host copy, reflective annotation reads can
 * fail even though the annotation itself is inert at runtime.
 *
 * NOTE: exact upstream element set could not be verified from here; this
 * permissive shape (optional string value, broad targets, binary retention)
 * accepts both `@AppSpecificApi` and `@AppSpecificApi("...")` usages.
 */
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.FIELD,
    AnnotationTarget.CONSTRUCTOR,
)
@Retention(AnnotationRetention.BINARY)
annotation class AppSpecificApi(val value: String = "")

package lk.lactoledger.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import org.junit.jupiter.api.Test;

/**
 * ADR-0006 D5: the Admin-only seam stays in step. Every @RequiresCollectionCenterAdmin names an action that is listed
 * in AdminOnlyActions, and every listed action is used. Each rule is a function, shown to fail on fixtures.
 */
class AdminOnlyActionsArchTest {

	// ---- fixtures: nested, so the project-wide rules skip them --------------------------------------------

	abstract static class ListedFixture {
		@RequiresCollectionCenterAdmin(action = "CREATE_STAFF_ACCOUNT")
		abstract void create();
	}

	abstract static class UnlistedFixture {
		@RequiresCollectionCenterAdmin(action = "DELETE_EVERYTHING")
		abstract void delete();
	}

	@RequiresCollectionCenterAdmin(action = "CREATE_COLLECTION_CENTER")
	abstract static class ClassLevelFixture {
	}

	// ---- rules --------------------------------------------------------------------------------------------

	/** The action names used by annotated methods and classes. */
	static Set<String> usedActions(JavaClasses classes) {
		Stream<String> onClasses = classes.stream().filter(c -> c.isAnnotatedWith(RequiresCollectionCenterAdmin.class))
				.map(c -> c.getAnnotationOfType(RequiresCollectionCenterAdmin.class).action());
		Stream<String> onMethods = classes.stream().flatMap(c -> c.getMethods().stream())
				.filter(m -> m.isAnnotatedWith(RequiresCollectionCenterAdmin.class))
				.map(m -> m.getAnnotationOfType(RequiresCollectionCenterAdmin.class).action());
		return Stream.concat(onClasses, onMethods).collect(java.util.stream.Collectors.toCollection(TreeSet::new));
	}

	/** Used actions that are not in the listed set. */
	static Set<String> unlistedActions(JavaClasses classes, Set<String> listed) {
		Set<String> used = usedActions(classes);
		used.removeAll(listed);
		return used;
	}

	/** Listed actions that no annotated method or class uses. */
	static Set<String> unusedActions(JavaClasses classes, Set<String> listed) {
		Set<String> unused = new TreeSet<>(listed);
		unused.removeAll(usedActions(classes));
		return unused;
	}

	private static JavaClasses fixtures() {
		return new ClassFileImporter().importClasses(ListedFixture.class, UnlistedFixture.class,
				ClassLevelFixture.class);
	}

	private static JavaClasses main() {
		return new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("lk.lactoledger");
	}

	// Given fixtures with a listed, an unlisted and a class-level action
	// When the rules are applied
	// Then the unlisted action is reported, and unused listed actions are reported (so the rules can fail)
	@Test
	void reqFuncAuth6_tbd07_givenFixtures_whenRulesApplied_thenUnlistedAndUnusedReported() {
		JavaClasses fixtures = fixtures();
		assertThat(usedActions(fixtures)).containsExactly("CREATE_COLLECTION_CENTER", "CREATE_STAFF_ACCOUNT",
				"DELETE_EVERYTHING");
		assertThat(unlistedActions(fixtures, Set.of("CREATE_STAFF_ACCOUNT", "CREATE_COLLECTION_CENTER")))
				.containsExactly("DELETE_EVERYTHING");
		assertThat(unusedActions(fixtures, Set.of("CREATE_STAFF_ACCOUNT", "NEVER_USED"))).containsExactly("NEVER_USED");
	}

	// Given every main class
	// When comparing the annotated actions with AdminOnlyActions.ACTIONS
	// Then every annotated action is listed, and every listed action is used by at least one annotated method
	@Test
	void reqFuncAuth6_tbd07_givenMainClasses_whenComparingToAdminOnlyActions_thenInStep() {
		JavaClasses classes = main();
		assertThat(classes.contain("lk.lactoledger.collectioncenter.CollectionCenterService")).isTrue();
		assertThat(unlistedActions(classes, AdminOnlyActions.ACTIONS)).isEmpty();
		assertThat(unusedActions(classes, AdminOnlyActions.ACTIONS)).isEmpty();
	}
}

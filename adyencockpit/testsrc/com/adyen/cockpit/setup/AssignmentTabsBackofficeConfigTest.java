package com.adyen.cockpit.setup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;
import org.springframework.core.io.ClassPathResource;

import com.adyen.cockpit.api.CockpitPermissions;

import de.hybris.bootstrap.annotations.UnitTest;

/**
 * The store-assignment tabs are offered to the roles that can open the editors behind them. The cockpit
 * administrator role holds no type permission on UserGroup, Employee or BaseStore, so it is not among them.
 */
@UnitTest
public class AssignmentTabsBackofficeConfigTest
{
	private static final String CONFIG = "adyencockpit-backoffice-config.xml";

	private String config() throws Exception
	{
		final ClassPathResource onClasspath = new ClassPathResource(CONFIG);
		if (onClasspath.exists())
		{
			return new String(onClasspath.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		}
		final File classes = new File(CockpitPermissions.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		return Files.readString(new File(new File(classes.getParentFile(), "resources"), CONFIG).toPath());
	}

	@Test
	public void everyAssignmentTabIsOfferedToAdministratorsAndNotToTheCockpitAdministratorRole() throws Exception
	{
		final Matcher matcher = Pattern.compile("<context[^>]*principal=\"([^\"]*)\"", Pattern.DOTALL).matcher(config());
		final List<Set<String>> principals = new ArrayList<>();
		while (matcher.find())
		{
			principals.add(Set.of(matcher.group(1).split(",")));
		}
		assertEquals("UserGroup, Employee and BaseStore", 3, principals.size());
		for (final Set<String> contextPrincipals : principals)
		{
			assertEquals(Set.of("admin", "backofficeadministratorrole"), contextPrincipals);
			assertFalse(contextPrincipals.contains(CockpitPermissions.ADMIN_GROUP));
		}
		assertTrue(config().contains("adyenCockpitStores") && config().contains("adyenCockpitPrincipals"));
	}
}

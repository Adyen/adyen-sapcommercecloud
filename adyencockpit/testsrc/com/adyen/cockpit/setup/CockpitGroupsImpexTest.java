package com.adyen.cockpit.setup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Test;
import org.springframework.core.io.ClassPathResource;

import com.adyen.cockpit.api.CockpitPermissions;

import de.hybris.bootstrap.annotations.UnitTest;

/** Cheap guards on the essential data that creates the cockpit groups. */
@UnitTest
public class CockpitGroupsImpexTest
{
	private static final String IMPEX = "impex/essentialdata-adyencockpit-groups.impex";

	private String impex() throws IOException, URISyntaxException
	{
		final ClassPathResource onClasspath = new ClassPathResource(IMPEX);
		if (onClasspath.exists())
		{
			return new String(onClasspath.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		}
		final File classes = new File(CockpitPermissions.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		return Files.readString(new File(new File(classes.getParentFile(), "resources"), IMPEX).toPath());
	}

	private record Row(String uid, String loginDisabled, String authorities)
	{
	}

	/** The data rows of the INSERT_UPDATE BackofficeRole block whose header has the given column. */
	private List<Row> rows(final String headerColumn) throws Exception
	{
		final List<String> lines = impex().lines().filter(l -> !l.isBlank() && !l.startsWith("#")).toList();
		final List<Row> rows = new java.util.ArrayList<>();
		boolean inBlock = false;
		for (final String line : lines)
		{
			if (line.startsWith("INSERT_UPDATE"))
			{
				assertTrue(line, line.startsWith("INSERT_UPDATE BackofficeRole"));
				inBlock = line.contains(headerColumn);
				continue;
			}
			if (inBlock)
			{
				final String[] cells = java.util.Arrays.stream(line.split(";")).map(String::trim).toArray(String[]::new);
				rows.add(cells.length == 4 ? new Row(cells[1], cells[2], cells[3]) : new Row(cells[1], null, cells[2]));
			}
		}
		return rows;
	}

	@Test
	public void theImpexCreatesTheFourRolesWithOneAuthorityEachAndLetsMembersLogIn() throws Exception
	{
		final List<Row> created = rows("backOfficeLoginDisabled");
		assertEquals(List.of(CockpitPermissions.VIEWER_GROUP, CockpitPermissions.OPERATOR_GROUP,
				CockpitPermissions.CONFIG_GROUP, CockpitPermissions.ADMIN_GROUP),
				created.stream().map(Row::uid).toList());
		for (final Row row : created)
		{
			assertEquals(row.uid(), "false", row.loginDisabled());
			assertFalse(row.uid(), row.authorities().contains(","));
		}
	}

	@Test
	public void backofficeAdministratorRoleGetsEveryCockpitAuthority() throws Exception
	{
		final List<Row> appended = rows("authorities[mode = merge]").stream()
				.filter(r -> r.uid().equals("backofficeadministratorrole")).toList();
		assertEquals(1, appended.size());
		assertEquals(rows("backOfficeLoginDisabled").stream().map(Row::authorities).collect(java.util.stream.Collectors.toSet()),
				java.util.Set.of(appended.get(0).authorities().split("\\s*,\\s*")));
	}

	@Test
	public void theImpexWritesNoNamesAndAddsNoExistingGroupToACockpitRole() throws Exception
	{
		for (final String header : impex().lines().filter(l -> l.startsWith("INSERT_UPDATE")).toList())
		{
			assertFalse(header, header.contains("groups("));
			assertFalse(header, header.contains("members"));
			assertFalse(header, header.contains("name"));
		}
	}

	@Test
	public void theAuthoritiesAreTheRolePrefixPlusTheUpperCaseUid()
	{
		assertEquals("ROLE_" + CockpitPermissions.VIEWER_GROUP.toUpperCase(), CockpitPermissions.VIEWER_AUTHORITY);
		assertEquals("ROLE_" + CockpitPermissions.OPERATOR_GROUP.toUpperCase(), CockpitPermissions.OPERATOR_AUTHORITY);
		assertEquals("ROLE_" + CockpitPermissions.CONFIG_GROUP.toUpperCase(), CockpitPermissions.CONFIG_AUTHORITY);
		assertEquals("ROLE_" + CockpitPermissions.ADMIN_GROUP.toUpperCase(), CockpitPermissions.ADMIN_AUTHORITY);
		assertNotNull(CockpitPermissions.defaultMatrix());
	}

	/** The perspective lists role authorities (what Backoffice compares), never group uids. */
	@Test
	public void everyAccessValueOfThePerspectiveIsAnAuthorityOfARoleTheImpexCreatesOrAppends() throws Exception
	{
		final File classes = new File(CockpitPermissions.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		final String widgets = Files.readString(
				new File(new File(classes.getParentFile(), "resources"), "adyencockpit-backoffice-widgets.xml").toPath());
		final java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("access=\"([^\"]*)\"").matcher(widgets);
		assertTrue("the perspective widget declares access", matcher.find());
		final java.util.Set<String> access = java.util.Set.of(matcher.group(1).split("\\s*,\\s*"));
		final java.util.Set<String> created = rows("backOfficeLoginDisabled").stream().map(Row::authorities)
				.collect(java.util.stream.Collectors.toSet());
		assertEquals("the four cockpit authorities", 4, access.size());
		assertEquals(created, access);
		assertTrue("not group uids", access.stream().noneMatch(a -> a.endsWith("group")));
		final java.util.Set<String> adminRole = rows("authorities[mode = merge]").stream()
				.filter(r -> r.uid().equals("backofficeadministratorrole"))
				.flatMap(r -> java.util.Arrays.stream(r.authorities().split("\\s*,\\s*")))
				.collect(java.util.stream.Collectors.toSet());
		assertTrue("administrators keep the perspective", adminRole.containsAll(access));
	}
}

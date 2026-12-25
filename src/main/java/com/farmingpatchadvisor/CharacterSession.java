package com.farmingpatchadvisor;

import java.util.Objects;
import javax.inject.Singleton;

/** An immutable identity token, replaced at login, logout or profile replacement. */
@Singleton
final class CharacterSession
{
	private volatile Token current = new Token(null);

	Token current() { return current; }

	boolean matches(String profile) { return Objects.equals(current.profile, profile); }

	void replace(String profile) { current = new Token(profile); }

	boolean accepts(Token token, String profile)
	{
		return token != null && token == current && token.profile != null
			&& token.profile.equals(profile);
	}

	static final class Token
	{
		final String profile;
		private Token(String profile) { this.profile = profile; }
	}
}

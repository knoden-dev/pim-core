package com.knoden.pim.profile;

import java.util.List;

/**
 * The people on this installation, as the people sharing it know them: whom someone may invite into
 * their household. Each edition says who that is - a server its accounts, a single-person edition
 * nobody else (it provides none). Never a directory for anyone outside the installation.
 */
public interface ProfileRoster {

    /** Everyone who may be named here, by id and the name shown for them. */
    List<Profile> profiles();
}

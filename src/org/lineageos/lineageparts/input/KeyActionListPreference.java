/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lineageparts.input;

import static org.lineageos.internal.util.DeviceKeysConstants.*;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.Log;

import androidx.preference.ListPreference;

import lineageos.providers.LineageSettings;

import org.lineageos.internal.util.KeyActions;
import org.lineageos.lineageparts.R;

import java.util.ArrayList;
import java.util.List;

/** Picks the action of a key or gesture. */
public class KeyActionListPreference extends ListPreference {
    private static final String TAG = "KeyActionListPreference";

    // The app picker of Settings
    private static final String SETTINGS_PACKAGE = "com.android.settings";
    private static final String SUB_SETTINGS_CLASS = "com.android.settings.SubSettings";
    private static final String APP_PICKER_FRAGMENT =
            "org.synkaeon.settings.fragments.miscellaneous.LaunchAppPicker";
    private static final String EXTRA_ACTION_SETTING = "launch_app_action_setting";
    private static final String EXTRA_SHOW_FRAGMENT = ":settings:show_fragment";
    private static final String EXTRA_SHOW_FRAGMENT_ARGUMENTS = ":settings:show_fragment_args";
    private static final String EXTRA_SHOW_FRAGMENT_TITLE = ":settings:show_fragment_title";

    private List<Action> mAvailableActions;
    private String mSetting;
    private Action mDefaultAction;
    private CharSequence mActionSummary;

    public KeyActionListPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        // The action is stored in callChangeListener.
        setPersistent(false);
        setSummaryProvider(preference -> mActionSummary);
    }

    /** Sets the setting this preference changes and the actions to offer, and shows its action. */
    void setActionSetting(String setting, Action defaultAction, List<Action> availableActions) {
        mAvailableActions = availableActions;
        mSetting = setting;
        mDefaultAction = defaultAction;
        refresh();
    }

    /** Shows the stored action, which the app picker changes too. */
    void refresh() {
        final Action action = Action.fromSettings(getContext().getContentResolver(), mSetting,
                mDefaultAction);
        setValue(Integer.toString(action.getValue()));
    }

    @Override
    public void setValue(String value) {
        final Action action = Action.fromIntSafe(Integer.parseInt(value));
        updateEntries(action);
        mActionSummary = action == Action.LAUNCH_APP
                ? getLaunchAppSummary() : KeyActions.getLabel(getContext(), action);
        super.setValue(value);
        notifyChanged();
    }

    /** Lists the available actions, and the current one even if it is not available. */
    private void updateEntries(Action current) {
        final List<Action> actions = new ArrayList<>(mAvailableActions);
        if (!actions.contains(current)) {
            actions.add(current);
        }
        setEntries(actions.stream().map(action -> KeyActions.getLabel(getContext(), action))
                .toArray(CharSequence[]::new));
        setEntryValues(actions.stream().map(action -> Integer.toString(action.getValue()))
                .toArray(CharSequence[]::new));
    }

    @Override
    public boolean callChangeListener(Object newValue) {
        final Action action = Action.fromIntSafe(Integer.parseInt((String) newValue));
        if (action == Action.LAUNCH_APP) {
            // The app picker sets the action once an app is picked.
            openAppPicker();
            return false;
        }
        if (!super.callChangeListener(newValue)) {
            return false;
        }
        LineageSettings.System.putIntForUser(getContext().getContentResolver(), mSetting,
                action.getValue(), UserHandle.USER_CURRENT);
        return true;
    }

    private void openAppPicker() {
        final Bundle args = new Bundle();
        args.putString(EXTRA_ACTION_SETTING, mSetting);
        getContext().startActivity(new Intent(Intent.ACTION_MAIN)
                .setClassName(SETTINGS_PACKAGE, SUB_SETTINGS_CLASS)
                .putExtra(EXTRA_SHOW_FRAGMENT, APP_PICKER_FRAGMENT)
                .putExtra(EXTRA_SHOW_FRAGMENT_ARGUMENTS, args)
                .putExtra(EXTRA_SHOW_FRAGMENT_TITLE, getTitle().toString()));
    }

    private CharSequence getLaunchAppSummary() {
        final Context context = getContext();
        final ContentResolver resolver = context.getContentResolver();
        final String app = LineageSettings.System.getStringForUser(resolver,
                getLaunchAppSetting(mSetting), UserHandle.USER_CURRENT);
        final ComponentName component =
                TextUtils.isEmpty(app) ? null : ComponentName.unflattenFromString(app);
        if (component == null) {
            return context.getString(R.string.launch_app_no_selection);
        }
        final PackageManager pm = context.getPackageManager();
        final CharSequence appLabel;
        try {
            appLabel = pm.getActivityInfo(component, 0).loadLabel(pm);
        } catch (PackageManager.NameNotFoundException e) {
            return context.getString(R.string.launch_app_not_installed);
        }
        final String shortcutId = LineageSettings.System.getStringForUser(resolver,
                getLaunchShortcutSetting(mSetting), UserHandle.USER_CURRENT);
        final CharSequence shortcutLabel = TextUtils.isEmpty(shortcutId)
                ? null : getShortcutLabel(component.getPackageName(), shortcutId);
        return shortcutLabel == null
                ? context.getString(R.string.launch_app_summary, appLabel)
                : context.getString(R.string.launch_app_shortcut_summary, appLabel, shortcutLabel);
    }

    private CharSequence getShortcutLabel(String packageName, String shortcutId) {
        final LauncherApps launcherApps = getContext().getSystemService(LauncherApps.class);
        final LauncherApps.ShortcutQuery query = new LauncherApps.ShortcutQuery()
                .setPackage(packageName)
                .setShortcutIds(List.of(shortcutId))
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                        | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST);
        final List<ShortcutInfo> shortcuts;
        try {
            shortcuts = launcherApps.getShortcuts(query, Process.myUserHandle());
        } catch (SecurityException | IllegalStateException e) {
            Log.w(TAG, "Failed to query shortcuts", e);
            return null;
        }
        if (shortcuts == null || shortcuts.isEmpty() || !shortcuts.get(0).isEnabled()) {
            return null;
        }
        final ShortcutInfo shortcut = shortcuts.get(0);
        return shortcut.getShortLabel() != null
                ? shortcut.getShortLabel() : shortcut.getLongLabel();
    }
}

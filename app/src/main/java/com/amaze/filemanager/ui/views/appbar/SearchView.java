/*
 * Copyright (C) 2014-2026 Arpit Khurana <arpitkh96@gmail.com>, Vishal Nehra <vishalmeham2@gmail.com>,
 * Emmanuel Messulam<emmanuelbendavid@gmail.com>, Raymond Lai <airwave209gt at gmail.com> and Contributors.
 *
 * This file is part of Amaze File Manager.
 *
 * Amaze File Manager is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.amaze.filemanager.ui.views.appbar;

import static android.content.Context.INPUT_METHOD_SERVICE;
import static android.os.Build.VERSION.SDK_INT;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;

import com.afollestad.materialdialogs.MaterialDialog;
import com.amaze.filemanager.R;
import com.amaze.filemanager.adapters.SearchRecyclerViewAdapter;
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchFileType;
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchFilterOptions;
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchMatcher;
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchResult;
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchResultListSorter;
import com.amaze.filemanager.fileoperations.filesystem.OpenMode;
import com.amaze.filemanager.filesystem.HybridFileParcelable;
import com.amaze.filemanager.filesystem.PasteHelper;
import com.amaze.filemanager.filesystem.files.sort.DirSortBy;
import com.amaze.filemanager.filesystem.files.sort.SortBy;
import com.amaze.filemanager.filesystem.files.sort.SortOrder;
import com.amaze.filemanager.filesystem.files.sort.SortType;
import com.amaze.filemanager.searchindex.SearchIndexManager;
import com.amaze.filemanager.ui.activities.MainActivity;
import com.amaze.filemanager.ui.activities.MainActivityViewModel;
import com.amaze.filemanager.ui.activities.SearchIndexActivity;
import com.amaze.filemanager.ui.dialogs.GeneralDialogCreation;
import com.amaze.filemanager.ui.dialogs.chooser.NekoChooserSheet;
import com.amaze.filemanager.ui.fragments.preferencefragments.PreferencesConstants;
import com.amaze.filemanager.ui.rename.BatchRenameDialog;
import com.amaze.filemanager.ui.selection.FileTypeFilter;
import com.amaze.filemanager.ui.selection.TimeFilter;
import com.amaze.filemanager.ui.theme.AppTheme;
import com.amaze.filemanager.utils.Utils;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.LayoutInflater;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.AppCompatButton;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.widget.NestedScrollView;
import androidx.lifecycle.LiveData;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import kotlinx.coroutines.Job;

/**
 * SearchView, a simple view to search
 *
 * @author Emmanuel on 2/8/2017, at 23:30.
 */
public class SearchView {

  private final MainActivity mainActivity;
  private final AppBar appbar;

  private final NestedScrollView searchViewLayout;
  private final AppCompatEditText searchViewEditText;

  private final AppCompatImageView clearImageView;
  private final AppCompatImageView backImageView;

  private final AppCompatTextView recentHintTV;
  private final AppCompatTextView searchResultsHintTV;
  private final AppCompatButton deepSearchButton;
  private final LinearLayout deepSearchContainer;

  private final ChipGroup recentChipGroup;
  private final Chip searchScopeOnlyChip;
  private final Chip searchScopeSubfoldersChip;
  private final AppCompatTextView searchScopePathTV;
  private final RecyclerView recyclerView;

  /** Optional folder the search is restricted to; null means the currently opened folder. */
  private String searchRootPath;

  /** Whether subfolders of the search root should be searched recursively. */
  private boolean includeSubfolders = false;

  private final SearchRecyclerViewAdapter searchRecyclerViewAdapter;

  /** Text to describe {@link SearchView#searchResultsSortButton} */
  private final AppCompatTextView searchResultsSortHintTV;

  /** The button to select how the results should be sorted */
  private final AppCompatButton searchResultsSortButton;

  /** The drawable used to indicate that the search results are sorted ascending */
  private final Drawable searchResultsSortAscDrawable;

  /** The drawable used to indicate that the search results are sorted descending */
  private final Drawable searchResultsSortDescDrawable;

  // 0 -> Basic Search
  // 1 -> Indexed Search
  // 2 -> Deep Search
  private int searchMode;

  private boolean enabled = false;

  private final AppCompatButton searchFilterButton;
  private final AppCompatTextView searchIndexStatusTV;
  private final Handler searchHandler = new Handler(Looper.getMainLooper());
  private final Runnable pendingSearch =
      new Runnable() {
        @Override
        public void run() {
          if (enabled) onSearch(false);
        }
      };
  private SearchFilterOptions filterOptions = new SearchFilterOptions();
  private boolean progressObserved = false;

  private final SortType defaultSortType = new SortType(SortBy.RELEVANCE, SortOrder.ASC);

  /** The selected sort type for the search results */
  private SortType sortType = defaultSortType;

  @SuppressWarnings("ConstantConditions")
  public SearchView(final AppBar appbar, MainActivity mainActivity) {

    this.mainActivity = mainActivity;
    this.appbar = appbar;

    searchViewLayout = mainActivity.findViewById(R.id.search_view);
    searchViewEditText = mainActivity.findViewById(R.id.search_edit_text);
    clearImageView = mainActivity.findViewById(R.id.search_close_btn);
    backImageView = mainActivity.findViewById(R.id.img_view_back);
    recentChipGroup = mainActivity.findViewById(R.id.searchRecentItemsChipGroup);
    ChipGroup searchScopeChipGroup = mainActivity.findViewById(R.id.searchScopeChipGroup);
    searchScopeOnlyChip =
        new Chip(new ContextThemeWrapper(mainActivity, R.style.ChipStyle));
    searchScopeOnlyChip.setId(View.generateViewId());
    searchScopeOnlyChip.setCheckable(true);
    searchScopeOnlyChip.setText(R.string.search_scope_only_folder);
    searchScopeSubfoldersChip =
        new Chip(new ContextThemeWrapper(mainActivity, R.style.ChipStyle));
    searchScopeSubfoldersChip.setId(View.generateViewId());
    searchScopeSubfoldersChip.setCheckable(true);
    searchScopeSubfoldersChip.setText(R.string.search_scope_include_subfolders);
    searchScopeChipGroup.setSingleSelection(true);
    searchScopeChipGroup.setSelectionRequired(true);
    searchScopeChipGroup.addView(searchScopeOnlyChip);
    searchScopeChipGroup.addView(searchScopeSubfoldersChip);
    searchScopePathTV = mainActivity.findViewById(R.id.searchScopePathTV);
    searchScopeOnlyChip.setChecked(true);
    searchScopeOnlyChip.setOnClickListener(
        v -> {
          if (!includeSubfolders) return;
          includeSubfolders = false;
          rerunSearchIfActive();
        });
    searchScopeSubfoldersChip.setOnClickListener(
        v -> {
          if (includeSubfolders) return;
          includeSubfolders = true;
          rerunSearchIfActive();
        });
    recentHintTV = mainActivity.findViewById(R.id.searchRecentHintTV);
    searchResultsHintTV = mainActivity.findViewById(R.id.searchResultsHintTV);
    deepSearchButton = mainActivity.findViewById(R.id.tryDeepSearchButton);
    deepSearchContainer = mainActivity.findViewById(R.id.deepSearchContainer);
    recyclerView = mainActivity.findViewById(R.id.searchRecyclerView);
    searchResultsSortHintTV = mainActivity.findViewById(R.id.searchResultsSortHintTV);
    searchResultsSortButton = mainActivity.findViewById(R.id.searchResultsSortButton);
    searchResultsSortAscDrawable =
        ResourcesCompat.getDrawable(
            mainActivity.getResources(),
            R.drawable.baseline_sort_24_asc_white,
            mainActivity.getTheme());
    searchResultsSortDescDrawable =
        ResourcesCompat.getDrawable(
            mainActivity.getResources(),
            R.drawable.baseline_sort_24_desc_white,
            mainActivity.getTheme());

    setUpSearchResultsSortButton();

    initRecentSearches(mainActivity);

    searchRecyclerViewAdapter = new SearchRecyclerViewAdapter();
    recyclerView.setAdapter(searchRecyclerViewAdapter);

    searchFilterButton = mainActivity.findViewById(R.id.searchFilterButton);
    searchIndexStatusTV = mainActivity.findViewById(R.id.searchIndexStatusTV);
    searchFilterButton.setOnClickListener(v -> showFilterDialog());
    searchIndexStatusTV.setOnClickListener(
        v -> mainActivity.startActivity(new Intent(mainActivity, SearchIndexActivity.class)));
    updateFilterButton();
    refreshIndexStatus();

    final View searchBatchBar = mainActivity.findViewById(R.id.searchBatchBar);
    final android.widget.TextView searchBatchCount =
        mainActivity.findViewById(R.id.searchBatchCount);
    searchRecyclerViewAdapter.setSelectionListener(
        (count, allSelected) -> {
          boolean active = searchRecyclerViewAdapter.isSelectionMode() || count > 0;
          if (active) {
            com.amaze.filemanager.ui.NekoAnim.slideIn(searchBatchBar);
          } else {
            com.amaze.filemanager.ui.NekoAnim.slideOut(searchBatchBar);
          }
          searchBatchCount.setText(
              mainActivity.getString(R.string.selection_selected_count, count));
        });
    mainActivity
        .findViewById(R.id.searchBatchCopy)
        .setOnClickListener(v -> batchClipboard(PasteHelper.OPERATION_COPY));
    mainActivity
        .findViewById(R.id.searchBatchMove)
        .setOnClickListener(v -> batchClipboard(PasteHelper.OPERATION_CUT));
    mainActivity.findViewById(R.id.searchBatchDelete).setOnClickListener(v -> confirmBatchDelete());
    mainActivity.findViewById(R.id.searchBatchShare).setOnClickListener(v -> batchShare());
    mainActivity.findViewById(R.id.searchBatchCompress).setOnClickListener(v -> batchCompress());
    mainActivity.findViewById(R.id.searchBatchRename).setOnClickListener(v -> batchRename());
    mainActivity
        .findViewById(R.id.searchBatchAll)
        .setOnClickListener(v -> searchRecyclerViewAdapter.selectAll());
    mainActivity
        .findViewById(R.id.searchBatchInverse)
        .setOnClickListener(v -> searchRecyclerViewAdapter.selectInverse());
    mainActivity
        .findViewById(R.id.searchBatchType)
        .setOnClickListener(v -> showSelectionTypeDialog());
    mainActivity
        .findViewById(R.id.searchBatchTime)
        .setOnClickListener(v -> showSelectionTimeDialog());
    mainActivity
        .findViewById(R.id.searchBatchClose)
        .setOnClickListener(v -> searchRecyclerViewAdapter.exitSelection());
    mainActivity
        .findViewById(R.id.searchSelectButton)
        .setOnClickListener(
            v -> {
              if (searchRecyclerViewAdapter.getItemCount() > 0) {
                searchRecyclerViewAdapter.enterSelection(null);
              }
            });

    clearImageView.setOnClickListener(
        v -> {
          // observers of last search are removed to stop updating the results
          searchHandler.removeCallbacks(pendingSearch);
          cancelLastSearch();

          searchViewEditText.setText("");
          clearRecyclerView();
        });

    backImageView.setOnClickListener(v -> appbar.getSearchView().hideSearchView());

    searchViewEditText.addTextChangedListener(
        new TextWatcher() {
          @Override
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          @Override
          public void onTextChanged(CharSequence s, int start, int before, int count) {

            if (count > 0) searchViewEditText.setError(null);

            String term = s == null ? "" : s.toString().trim();
            searchHandler.removeCallbacks(pendingSearch);
            if (term.isEmpty()) {
              cancelLastSearch();
              clearRecyclerView();
            } else {
              searchHandler.postDelayed(pendingSearch, 150);
            }
          }

          @Override
          public void afterTextChanged(Editable s) {}
        });

    searchViewEditText.setOnEditorActionListener(
        (v, actionId, event) -> {
          if (actionId == EditorInfo.IME_ACTION_SEARCH) {

            searchHandler.removeCallbacks(pendingSearch);
            Utils.hideKeyboard(mainActivity);

            return onSearch(true);
          }

          return false;
        });

    deepSearchButton.setOnClickListener(
        v -> {
          String s = getSearchTerm();
          if (s.isEmpty()) return;
          searchHandler.removeCallbacks(pendingSearch);
          cancelLastSearch();
          includeSubfolders = true;
          searchScopeSubfoldersChip.setChecked(true);
          deepSearchContainer.setVisibility(View.GONE);
          performSearch(s, true);
        });

    initSearchViewColor(mainActivity);
  }

  @SuppressWarnings("ConstantConditions")
  private boolean onSearch(boolean shouldSave) {

    String s = getSearchTerm();

    if (s.isEmpty()) {
      searchViewEditText.setError(mainActivity.getString(R.string.field_empty));
      searchViewEditText.requestFocus();
      return false;
    }

    performSearch(s, shouldSave);

    return true;
  }

  private void basicSearch(String s) {
    performSearch(s, false);
  }

  @SuppressWarnings("ConstantConditions")
  private void performSearch(String s, boolean shouldSave) {
    if (s == null || s.isEmpty()) {
      clearRecyclerView();
      return;
    }

    cancelLastSearch();

    searchResultsHintTV.setVisibility(View.VISIBLE);
    searchResultsSortButton.setVisibility(View.VISIBLE);
    searchResultsSortHintTV.setVisibility(View.VISIBLE);

    OpenMode openMode =
        mainActivity.getCurrentMainFragment().getMainFragmentViewModel().getOpenMode();
    boolean canDeepSearch = openMode != OpenMode.CUSTOM && openMode != OpenMode.TRASH_BIN;

    String searchPath = getEffectiveSearchPath();
    MainActivityViewModel viewModel =
        mainActivity.getCurrentMainFragment().getMainActivityViewModel();

    boolean indexReady =
        openMode == OpenMode.FILE
            && SearchIndexManager.INSTANCE.isEnabled(mainActivity)
            && SearchIndexManager.INSTANCE.getCachedEntryCount() > 0;

    LiveData<List<SearchResult>> results;
    if (indexReady) {
      results =
          viewModel.indexedSearch(
              mainActivity, s, searchPath, filterOptions, includeSubfolders, false);
      deepSearchContainer.setVisibility(View.GONE);
      searchMode = 0;
    } else if (includeSubfolders && canDeepSearch) {
      results = viewModel.deepSearch(mainActivity, s, searchPath, filterOptions);
      deepSearchContainer.setVisibility(View.GONE);
      searchMode = 0;
    } else {
      results = viewModel.basicSearch(mainActivity, s, searchPath, filterOptions);
      if (canDeepSearch && searchRootPath == null) {
        deepSearchContainer.setVisibility(View.VISIBLE);
        deepSearchButton.setText(mainActivity.getString(R.string.try_deep_search));
        searchMode = 1;
      } else {
        deepSearchContainer.setVisibility(View.GONE);
        searchMode = 0;
      }
    }
    results.observe(
        mainActivity.getCurrentMainFragment().getViewLifecycleOwner(),
        hybridFileParcelables -> updateResultList(hybridFileParcelables, s));
    refreshIndexStatus();

    if (shouldSave) saveRecentPreference(s);
  }

  /** Returns the folder path the current search should be restricted to. */
  private String getEffectiveSearchPath() {
    if (searchRootPath != null && !searchRootPath.isEmpty()) return searchRootPath;
    MainActivity activity = mainActivity;
    if (activity.getCurrentMainFragment() != null
        && activity.getCurrentMainFragment().getMainFragmentViewModel() != null) {
      String path = activity.getCurrentMainFragment().getMainFragmentViewModel().getCurrentPath();
      return path != null ? path : "";
    }
    return "";
  }

  private void rerunSearchIfActive() {
    if (!enabled) return;
    String s = getSearchTerm();
    if (s == null || s.isEmpty()) return;
    searchHandler.removeCallbacks(pendingSearch);
    onSearch(false);
  }

  private void saveRecentPreference(String s) {

    String preferenceString =
        PreferenceManager.getDefaultSharedPreferences(mainActivity)
            .getString(PreferencesConstants.PREFERENCE_RECENT_SEARCH_ITEMS, null);

    ArrayList<String> recentSearches =
        preferenceString != null
            ? new Gson().fromJson(preferenceString, new TypeToken<ArrayList<String>>() {}.getType())
            : new ArrayList<>();

    if (s.isEmpty() || recentSearches.contains(s)) return;

    recentSearches.add(s);

    if (recentSearches.size() > 5) recentSearches.remove(0);

    PreferenceManager.getDefaultSharedPreferences(mainActivity)
        .edit()
        .putString(
            PreferencesConstants.PREFERENCE_RECENT_SEARCH_ITEMS, new Gson().toJson(recentSearches))
        .apply();

    initRecentSearches(mainActivity);
  }

  private void initRecentSearches(Context context) {

    String preferenceString =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getString(PreferencesConstants.PREFERENCE_RECENT_SEARCH_ITEMS, null);

    if (preferenceString == null) {
      recentHintTV.setVisibility(View.GONE);
      recentChipGroup.setVisibility(View.GONE);
      return;
    }

    recentHintTV.setVisibility(View.VISIBLE);
    recentChipGroup.setVisibility(View.VISIBLE);

    recentChipGroup.removeAllViews();

    ArrayList<String> recentSearches =
        new Gson().fromJson(preferenceString, new TypeToken<ArrayList<String>>() {}.getType());

    for (String string : recentSearches) {
      Chip chip = new Chip(new ContextThemeWrapper(context, R.style.ChipStyle));

      chip.setText(string);

      recentChipGroup.addView(chip);

      chip.setOnClickListener(
          v -> {
            String s = ((Chip) v).getText().toString();

            searchViewEditText.setText(s);

            Utils.hideKeyboard(mainActivity);

            performSearch(s, true);
          });
    }
  }

  private void resetSearchMode() {
    searchMode = 0;
    deepSearchButton.setText(mainActivity.getString(R.string.try_indexed_search));
    deepSearchContainer.setVisibility(View.GONE);
  }

  /**
   * Updates the list of results displayed in {@link SearchView#searchRecyclerViewAdapter} sorted
   * according to the current {@link SearchView#sortType}
   *
   * @param newResults The list of results that should be displayed
   * @param searchTerm The search term that resulted in the search results
   */
  private void updateResultList(List<SearchResult> newResults, String searchTerm) {
    if (newResults != null) {
      ArrayList<SearchResult> items = new ArrayList<>(newResults);
      Collections.sort(
          items, new SearchResultListSorter(DirSortBy.NONE_ON_TOP, sortType, searchTerm));
      searchRecyclerViewAdapter.submitList(items);
      searchResultsHintTV.setText(
          mainActivity.getString(R.string.search_results_count, items.size()));
    } else {
      searchResultsHintTV.setText(mainActivity.getString(R.string.search_results_count, 0));
    }
  }

  /** show search view with a circular reveal animation */
  public void revealSearchView() {
    final int START_RADIUS = 16;
    int endRadius = Math.max(appbar.getToolbar().getWidth(), appbar.getToolbar().getHeight());

    resetSearchMode();
    resetSearchResultsSortButton();
    clearRecyclerView();
    filterOptions = new SearchFilterOptions();
    updateFilterButton();
    refreshIndexStatus();
    if (!progressObserved) {
      progressObserved = true;
      SearchIndexManager.INSTANCE
          .getProgress()
          .observe(mainActivity, progress -> refreshIndexStatus());
    }
    Thread statsThread =
        new Thread(
            () -> {
              SearchIndexManager.INSTANCE.refreshStats(mainActivity);
              mainActivity.runOnUiThread(this::refreshIndexStatus);
            });
    statsThread.start();
    searchRootPath = null;
    includeSubfolders = false;
    searchScopeOnlyChip.setChecked(true);
    searchScopePathTV.setVisibility(View.GONE);

    Animator animator;
    if (SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
      int[] searchCoords = new int[2];
      View searchItem =
          appbar
              .getToolbar()
              .findViewById(R.id.search); // It could change position, get it every time
      searchViewEditText.setText("");
      searchItem.getLocationOnScreen(searchCoords);
      animator =
          ViewAnimationUtils.createCircularReveal(
              searchViewLayout,
              searchCoords[0] + 32,
              searchCoords[1] - 16,
              START_RADIUS,
              endRadius);
    } else {
      // TODO:ViewAnimationUtils.createCircularReveal
      animator = ObjectAnimator.ofFloat(searchViewLayout, "alpha", 0f, 1f);

      searchViewLayout.bringToFront(); // since android:elevation won't work
      searchViewEditText.requestFocus(); // for keyboard auto-popup
    }

    mainActivity.showSmokeScreen();
    mainActivity.hideFab();

    animator.setInterpolator(new AccelerateDecelerateInterpolator());
    animator.setDuration(600);
    searchViewLayout.setVisibility(View.VISIBLE);
    animator.start();
    animator.addListener(
        new Animator.AnimatorListener() {
          @Override
          public void onAnimationStart(Animator animation) {}

          @Override
          public void onAnimationEnd(Animator animation) {
            searchViewEditText.requestFocus();
            InputMethodManager imm =
                (InputMethodManager) mainActivity.getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.showSoftInput(searchViewEditText, InputMethodManager.SHOW_IMPLICIT);
            enabled = true;
          }

          @Override
          public void onAnimationCancel(Animator animation) {}

          @Override
          public void onAnimationRepeat(Animator animation) {}
        });
  }

  /**
   * Opens the search view restricted to the given folder. Subfolders are included so the user can
   * find anything inside that folder.
   */
  public void revealSearchViewForFolder(String folderPath, String folderName) {
    revealSearchView();
    searchRootPath = folderPath;
    includeSubfolders = true;
    searchScopeSubfoldersChip.setChecked(true);
    String displayName = folderName != null && !folderName.isEmpty() ? folderName : folderPath;
    searchScopePathTV.setText(
        mainActivity.getString(R.string.searching_in_folder, displayName));
    searchScopePathTV.setVisibility(View.VISIBLE);
  }

  /**
   * Sets up the {@link SearchView#searchResultsSortButton} to show a dialog when it is clicked. The
   * text and icon of {@link SearchView#searchResultsSortButton} is also set to the current {@link
   * SearchView#sortType}
   */
  private void setUpSearchResultsSortButton() {
    searchResultsSortButton.setOnClickListener(v -> showSearchResultsSortDialog());
    updateSearchResultsSortButtonDisplay();
  }

  /** Builds and shows a dialog for selection which sort should be applied for the search results */
  private void showSearchResultsSortDialog() {
    int accentColor = mainActivity.getAccent();
    new MaterialDialog.Builder(mainActivity)
        .items(R.array.sortbySearch)
        .itemsCallbackSingleChoice(
            sortType.getSortBy().getIndex(), (dialog, itemView, which, text) -> true)
        .negativeText(R.string.ascending)
        .positiveColor(accentColor)
        .onNegative(
            (dialog, which) -> onSortTypeSelected(dialog, dialog.getSelectedIndex(), SortOrder.ASC))
        .positiveText(R.string.descending)
        .negativeColor(accentColor)
        .onPositive(
            (dialog, which) ->
                onSortTypeSelected(dialog, dialog.getSelectedIndex(), SortOrder.DESC))
        .title(R.string.sort_by)
        .build()
        .show();
  }

  private void onSortTypeSelected(MaterialDialog dialog, int index, SortOrder sortOrder) {
    this.sortType = new SortType(SortBy.getSortBy(index), sortOrder);
    dialog.dismiss();
    updateSearchResultsSortButtonDisplay();
    LiveData<List<SearchResult>> lastSearchLiveData =
        mainActivity.getCurrentMainFragment().getMainActivityViewModel().getLastSearchLiveData();
    updateResultList(lastSearchLiveData.getValue(), getSearchTerm());
  }

  private void resetSearchResultsSortButton() {
    sortType = defaultSortType;
    updateSearchResultsSortButtonDisplay();
  }

  /** Updates the text and icon of {@link SearchView#searchResultsSortButton} */
  private void updateSearchResultsSortButtonDisplay() {
    searchResultsSortButton.setText(sortType.getSortBy().toResourceString(mainActivity));
    setSearchResultSortOrderIcon();
  }

  /**
   * Updates the icon of {@link SearchView#searchResultsSortButton} and colors it to fit the text
   * color
   */
  private void setSearchResultSortOrderIcon() {
    Drawable orderDrawable;
    switch (sortType.getSortOrder()) {
      default:
      case ASC:
        orderDrawable = searchResultsSortAscDrawable;
        break;
      case DESC:
        orderDrawable = searchResultsSortDescDrawable;
        break;
    }

    orderDrawable.setColorFilter(
        new PorterDuffColorFilter(
            mainActivity
                .getResources()
                .getColor(com.google.android.material.R.color.accent_material_light),
            PorterDuff.Mode.SRC_ATOP));
    searchResultsSortButton.setCompoundDrawablesWithIntrinsicBounds(
        null, null, orderDrawable, null);
  }

  /** hide search view with a circular reveal animation */
  public void hideSearchView() {
    final int END_RADIUS = 16;
    int startRadius = Math.max(searchViewLayout.getWidth(), searchViewLayout.getHeight());
    Animator animator;
    if (SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
      int[] searchCoords = new int[2];
      View searchItem =
          appbar
              .getToolbar()
              .findViewById(R.id.search); // It could change position, get it every time
      searchViewEditText.setText("");
      searchItem.getLocationOnScreen(searchCoords);
      animator =
          ViewAnimationUtils.createCircularReveal(
              searchViewLayout,
              searchCoords[0] + 32,
              searchCoords[1] - 16,
              startRadius,
              END_RADIUS);
    } else {
      // TODO: ViewAnimationUtils.createCircularReveal
      animator = ObjectAnimator.ofFloat(searchViewLayout, "alpha", 1f, 0f);
    }

    searchHandler.removeCallbacks(pendingSearch);
    cancelLastSearch();
    clearRecyclerView();
    searchRootPath = null;
    includeSubfolders = false;

    // removing background fade view
    mainActivity.hideSmokeScreen();
    mainActivity.showFab();
    animator.setInterpolator(new AccelerateDecelerateInterpolator());
    animator.setDuration(600);
    animator.start();
    animator.addListener(
        new Animator.AnimatorListener() {
          @Override
          public void onAnimationStart(Animator animation) {}

          @Override
          public void onAnimationEnd(Animator animation) {
            searchViewLayout.setVisibility(View.GONE);
            enabled = false;
            InputMethodManager inputMethodManager =
                (InputMethodManager) mainActivity.getSystemService(INPUT_METHOD_SERVICE);
            inputMethodManager.hideSoftInputFromWindow(
                searchViewEditText.getWindowToken(), InputMethodManager.HIDE_IMPLICIT_ONLY);
          }

          @Override
          public void onAnimationCancel(Animator animation) {}

          @Override
          public void onAnimationRepeat(Animator animation) {}
        });
  }

  public boolean isEnabled() {
    return enabled;
  }

  public boolean isShown() {
    return searchViewLayout.isShown();
  }

  private void initSearchViewColor(MainActivity a) {
    AppTheme theme = a.getAppTheme();
    switch (theme) {
      case LIGHT:
        searchViewLayout.setBackgroundResource(R.drawable.search_view_shape);
        searchViewEditText.setTextColor(Utils.getColor(a, android.R.color.black));
        clearImageView.setColorFilter(
            ContextCompat.getColor(a, android.R.color.black), PorterDuff.Mode.SRC_ATOP);
        backImageView.setColorFilter(
            ContextCompat.getColor(a, android.R.color.black), PorterDuff.Mode.SRC_ATOP);
        break;
      case DARK:
      case BLACK:
        if (theme == AppTheme.DARK) {
          searchViewLayout.setBackgroundResource(R.drawable.search_view_shape_holo_dark);
        } else {
          searchViewLayout.setBackgroundResource(R.drawable.search_view_shape_black);
        }
        searchViewEditText.setTextColor(Utils.getColor(a, android.R.color.white));
        clearImageView.setColorFilter(
            ContextCompat.getColor(a, android.R.color.white), PorterDuff.Mode.SRC_ATOP);
        backImageView.setColorFilter(
            ContextCompat.getColor(a, android.R.color.white), PorterDuff.Mode.SRC_ATOP);
        break;
      default:
        break;
    }
  }

  private void batchClipboard(int op) {
    List<SearchResult> selected = searchRecyclerViewAdapter.selectedResults();
    if (selected.isEmpty()) return;
    HybridFileParcelable[] files = new HybridFileParcelable[selected.size()];
    for (int i = 0; i < selected.size(); i++) files[i] = selected.get(i).getFile();
    PasteHelper helper = new PasteHelper(mainActivity, op, files);
    mainActivity.setPaste(helper);
    mainActivity.invalidatePasteSnackbar(true);
    int msgRes =
        op == PasteHelper.OPERATION_COPY
            ? R.string.search_batch_copied
            : R.string.search_batch_moved;
    Toast.makeText(
            mainActivity, mainActivity.getString(msgRes, files.length), Toast.LENGTH_SHORT)
        .show();
    searchRecyclerViewAdapter.exitSelection();
    hideSearchView();
  }

  private void confirmBatchDelete() {
    final List<SearchResult> selected = searchRecyclerViewAdapter.selectedResults();
    if (selected.isEmpty()) return;
    MaterialDialog.Builder builder = new MaterialDialog.Builder(mainActivity);
    builder.theme(mainActivity.getAppTheme().getMaterialDialogTheme());
    builder.title(R.string.search_batch_delete_confirm_title);
    builder.content(
        mainActivity.getString(R.string.search_batch_delete_confirm_content, selected.size()));
    builder.positiveText(R.string.delete);
    builder.negativeText(R.string.cancel);
    builder.positiveColor(mainActivity.getAccent());
    builder.negativeColor(mainActivity.getAccent());
    builder.onPositive(
        (dialog, which) -> {
          dialog.dismiss();
          ArrayList<HybridFileParcelable> files = new ArrayList<>();
          for (SearchResult r : selected) files.add(r.getFile());
          searchRecyclerViewAdapter.exitSelection();
          mainActivity.mainActivityHelper.deleteFiles(files, false);
          searchHandler.postDelayed(
              () -> {
                if (enabled && !getSearchTerm().isEmpty()) onSearch(false);
              },
              1000);
        });
    builder.show();
  }

  private void batchShare() {
    List<SearchResult> selected = searchRecyclerViewAdapter.selectedResults();
    ArrayList<Uri> uris = new ArrayList<>();
    for (SearchResult r : selected) {
      if (r.getFile().isDirectory()) continue;
      try {
        uris.add(
            FileProvider.getUriForFile(
                mainActivity,
                mainActivity.getPackageName(),
                new File(r.getFile().getPath())));
      } catch (Throwable ignored) {
        // skip files without a shareable provider path
      }
    }
    if (uris.isEmpty()) {
      Toast.makeText(mainActivity, R.string.search_batch_share_empty, Toast.LENGTH_SHORT).show();
      return;
    }
    NekoChooserSheet.INSTANCE.showShare(mainActivity, uris, "*/*");
    searchRecyclerViewAdapter.exitSelection();
  }

  private void showSelectionTypeDialog() {
    FileTypeFilter[] values = FileTypeFilter.values();
    String[] labels = new String[values.length];
    for (int i = 0; i < values.length; i++) {
      labels[i] = mainActivity.getString(values[i].getTitleRes());
    }
    new AlertDialog.Builder(mainActivity)
        .setTitle(R.string.selection_by_type_title)
        .setItems(
            labels,
            (dialog, which) -> {
              if (!searchRecyclerViewAdapter.isSelectionMode()) {
                searchRecyclerViewAdapter.enterSelection(null);
              }
              searchRecyclerViewAdapter.selectByType(values[which]);
            })
        .setNegativeButton(R.string.cancel, null)
        .show();
  }

  private void showSelectionTimeDialog() {
    TimeFilter[] values = TimeFilter.values();
    String[] labels = new String[values.length];
    for (int i = 0; i < values.length; i++) {
      labels[i] = mainActivity.getString(values[i].getTitleRes());
    }
    new AlertDialog.Builder(mainActivity)
        .setTitle(R.string.selection_by_time_title)
        .setItems(
            labels,
            (dialog, which) -> {
              if (!searchRecyclerViewAdapter.isSelectionMode()) {
                searchRecyclerViewAdapter.enterSelection(null);
              }
              searchRecyclerViewAdapter.selectByTime(values[which]);
            })
        .setNegativeButton(R.string.cancel, null)
        .show();
  }

  private void batchCompress() {
    List<SearchResult> selected = searchRecyclerViewAdapter.selectedResults();
    if (selected.isEmpty()) return;
    ArrayList<HybridFileParcelable> files = new ArrayList<>();
    for (SearchResult r : selected) files.add(r.getFile());
    String basePath = Environment.getExternalStorageDirectory().getAbsolutePath();
    try {
      File parent = new File(files.get(0).getPath()).getParentFile();
      if (parent != null) basePath = parent.getAbsolutePath();
    } catch (Throwable ignored) {
      // keep the external storage fallback
    }
    searchRecyclerViewAdapter.exitSelection();
    GeneralDialogCreation.showCompressDialog(mainActivity, files, basePath);
  }

  private void batchRename() {
    List<SearchResult> selected = searchRecyclerViewAdapter.selectedResults();
    if (selected.isEmpty()) return;
    ArrayList<File> files = new ArrayList<>();
    for (SearchResult r : selected) {
      File f = new File(r.getFile().getPath());
      if (f.exists()) files.add(f);
    }
    searchRecyclerViewAdapter.exitSelection();
    if (files.isEmpty()) return;
    BatchRenameDialog.showWithRunnable(
        mainActivity,
        files,
        () -> {
          if (enabled && !getSearchTerm().isEmpty()) onSearch(false);
        });
  }

  private void refreshIndexStatus() {
    boolean enabledIndex = SearchIndexManager.INSTANCE.isEnabled(mainActivity);
    boolean building = SearchIndexManager.INSTANCE.getBuilding();
    int count = SearchIndexManager.INSTANCE.getCachedEntryCount();
    if (!enabledIndex) {
      searchIndexStatusTV.setText(R.string.search_mode_live);
    } else if (building) {
      searchIndexStatusTV.setText(R.string.search_mode_index_building);
    } else if (count > 0) {
      searchIndexStatusTV.setText(
          mainActivity.getString(R.string.search_mode_index_count, count));
    } else {
      searchIndexStatusTV.setText(R.string.search_mode_index_empty);
    }
  }

  private void updateFilterButton() {
    int active = filterOptions.activeFilterCount();
    if (active > 0) {
      searchFilterButton.setText(
          mainActivity.getString(R.string.search_filter_button_active, active));
    } else {
      searchFilterButton.setText(R.string.search_filter_button);
    }
  }

  private void showFilterDialog() {
    final MaterialDialog.Builder builder = new MaterialDialog.Builder(mainActivity);
    builder.theme(mainActivity.getAppTheme().getMaterialDialogTheme());
    builder.title(R.string.search_filter_title);
    View view =
        LayoutInflater.from(mainActivity).inflate(R.layout.dialog_search_filter, null, false);
    builder.customView(view, true);

    final ChipGroup typeGroup = view.findViewById(R.id.filterTypeGroup);
    String[] typeLabels = mainActivity.getResources().getStringArray(R.array.search_filter_types);
    SearchFileType[] types = SearchFileType.values();
    for (int i = 0; i < types.length && i < typeLabels.length; i++) {
      Chip chip = new Chip(new ContextThemeWrapper(mainActivity, R.style.ChipStyle));
      chip.setId(View.generateViewId());
      chip.setCheckable(true);
      chip.setText(typeLabels[i]);
      chip.setTag(types[i]);
      typeGroup.addView(chip);
      if (types[i] == filterOptions.getType()) typeGroup.check(chip.getId());
    }

    final ChipGroup timeGroup = view.findViewById(R.id.filterTimeGroup);
    String[] timeLabels = mainActivity.getResources().getStringArray(R.array.search_filter_times);
    int selectedTime = 0;
    long now = System.currentTimeMillis();
    if (filterOptions.getMinTime() != null) {
      long diffDays = (now - filterOptions.getMinTime()) / (24L * 60 * 60 * 1000);
      selectedTime = diffDays <= 1 ? 1 : diffDays <= 8 ? 2 : diffDays <= 31 ? 3 : 4;
    }
    for (int i = 0; i < timeLabels.length; i++) {
      Chip chip = new Chip(new ContextThemeWrapper(mainActivity, R.style.ChipStyle));
      chip.setId(View.generateViewId());
      chip.setCheckable(true);
      chip.setText(timeLabels[i]);
      chip.setTag(i);
      timeGroup.addView(chip);
      if (i == selectedTime) timeGroup.check(chip.getId());
    }

    final EditText minSizeET = view.findViewById(R.id.filterMinSize);
    final EditText maxSizeET = view.findViewById(R.id.filterMaxSize);
    if (filterOptions.getMinSize() != null) {
      minSizeET.setText(formatMb(filterOptions.getMinSize()));
    }
    if (filterOptions.getMaxSize() != null) {
      maxSizeET.setText(formatMb(filterOptions.getMaxSize()));
    }
    ((CheckBox) view.findViewById(R.id.filterRegex)).setChecked(filterOptions.getRegex());
    ((CheckBox) view.findViewById(R.id.filterCaseSensitive))
        .setChecked(filterOptions.getCaseSensitive());
    ((CheckBox) view.findViewById(R.id.filterWholeWord))
        .setChecked(filterOptions.getWholeWord());
    ((CheckBox) view.findViewById(R.id.filterContent))
        .setChecked(filterOptions.getSearchContent());

    builder.positiveText(R.string.ok);
    builder.negativeText(R.string.clear);
    builder.positiveColor(mainActivity.getAccent());
    builder.negativeColor(mainActivity.getAccent());
    builder.autoDismiss(false);
    builder.onPositive(
        (dialog, which) -> {
          SearchFileType type = SearchFileType.ALL;
          int checkedTypeId = typeGroup.getCheckedChipId();
          if (checkedTypeId != View.NO_ID) {
            View chip = typeGroup.findViewById(checkedTypeId);
            if (chip != null && chip.getTag() instanceof SearchFileType) {
              type = (SearchFileType) chip.getTag();
            }
          }
          Integer timeSelection = 0;
          int checkedTimeId = timeGroup.getCheckedChipId();
          if (checkedTimeId != View.NO_ID) {
            View chip = timeGroup.findViewById(checkedTimeId);
            if (chip != null && chip.getTag() instanceof Integer) {
              timeSelection = (Integer) chip.getTag();
            }
          }
          boolean regex = ((CheckBox) view.findViewById(R.id.filterRegex)).isChecked();
          boolean caseSensitive =
              ((CheckBox) view.findViewById(R.id.filterCaseSensitive)).isChecked();
          boolean wholeWord = ((CheckBox) view.findViewById(R.id.filterWholeWord)).isChecked();
          boolean content = ((CheckBox) view.findViewById(R.id.filterContent)).isChecked();
          Long minSize = parseMb(minSizeET.getText().toString());
          Long maxSize = parseMb(maxSizeET.getText().toString());
          Long minTime = resolveMinTime(timeSelection, now);

          if (regex) {
            String term = getSearchTerm();
            if (!term.isEmpty() && !SearchMatcher.INSTANCE.isRegexValid(term)) {
              Toast.makeText(mainActivity, R.string.search_filter_invalid_regex, Toast.LENGTH_SHORT)
                  .show();
              return;
            }
          }

          filterOptions =
              new SearchFilterOptions(
                  regex,
                  caseSensitive,
                  wholeWord,
                  content,
                  type,
                  minSize,
                  maxSize,
                  minTime,
                  null);
          updateFilterButton();
          dialog.dismiss();
          rerunSearchIfActive();
        });
    builder.onNegative(
        (dialog, which) -> {
          filterOptions = new SearchFilterOptions();
          updateFilterButton();
          dialog.dismiss();
          rerunSearchIfActive();
        });
    builder.build().show();
  }

  private Long resolveMinTime(int selection, long now) {
    switch (selection) {
      case 1:
        {
          Calendar c = Calendar.getInstance();
          c.set(Calendar.HOUR_OF_DAY, 0);
          c.set(Calendar.MINUTE, 0);
          c.set(Calendar.SECOND, 0);
          c.set(Calendar.MILLISECOND, 0);
          return c.getTimeInMillis();
        }
      case 2:
        return now - 7L * 24 * 60 * 60 * 1000;
      case 3:
        return now - 30L * 24 * 60 * 60 * 1000;
      case 4:
        {
          Calendar c = Calendar.getInstance();
          c.set(Calendar.DAY_OF_YEAR, 1);
          c.set(Calendar.HOUR_OF_DAY, 0);
          c.set(Calendar.MINUTE, 0);
          c.set(Calendar.SECOND, 0);
          c.set(Calendar.MILLISECOND, 0);
          return c.getTimeInMillis();
        }
      default:
        return null;
    }
  }

  private Long parseMb(String raw) {
    if (raw == null) return null;
    String t = raw.trim();
    if (t.isEmpty()) return null;
    try {
      double value = Double.parseDouble(t);
      if (value <= 0) return null;
      return (long) (value * 1024 * 1024);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private String formatMb(long bytes) {
    double mb = bytes / (1024.0 * 1024.0);
    if (mb == Math.rint(mb)) return String.valueOf((long) mb);
    return String.format(java.util.Locale.US, "%.2f", mb);
  }

  private void clearRecyclerView() {
    searchRecyclerViewAdapter.exitSelection();
    searchRecyclerViewAdapter.submitList(Collections.emptyList());

    deepSearchContainer.setVisibility(View.GONE);

    searchResultsHintTV.setVisibility(View.GONE);
    searchResultsSortHintTV.setVisibility(View.GONE);
    searchResultsSortButton.setVisibility(View.GONE);
  }

  private SpannableString getSpannableText(String s1, String s2) {

    SpannableString spannableString = new SpannableString(s1 + " " + s2);

    spannableString.setSpan(
        new ForegroundColorSpan(mainActivity.getCurrentColorPreference().getAccent()),
        s1.length() + 1,
        spannableString.length(),
        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    spannableString.setSpan(
        new StyleSpan(Typeface.BOLD),
        s1.length() + 1,
        spannableString.length(),
        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

    return spannableString;
  }

  /**
   * Returns the current text in {@link SearchView#searchViewEditText}
   *
   * @return The current search text
   */
  private String getSearchTerm() {
    return searchViewEditText.getText().toString().trim();
  }

  private void cancelLastSearch() {
    MainActivityViewModel viewModel =
        mainActivity.getCurrentMainFragment().getMainActivityViewModel();

    // remove all observers
    viewModel
        .getLastSearchLiveData()
        .removeObservers(mainActivity.getCurrentMainFragment().getViewLifecycleOwner());

    // stop the job
    Job lastJob = viewModel.getLastSearchJob();
    if (lastJob != null) {
      lastJob.cancel(new CancellationException("Search outdated"));
    }
  }
}

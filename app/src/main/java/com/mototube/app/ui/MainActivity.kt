package com.mototube.app.ui

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.mototube.app.data.AuthManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mototube.app.MotoTubeApp
import com.mototube.app.R
import com.mototube.app.data.ChannelSubscription
import com.mototube.app.data.VideoItem
import com.mototube.app.data.YouTubeApi
import com.mototube.app.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var homeAdapter: VideoAdapter
    private lateinit var searchAdapter: VideoAdapter
    private lateinit var libVideoAdapter: VideoAdapter

    private val categorySpecs = listOf(
        "popular" to R.string.cat_popular,
        "subs" to R.string.cat_subs,
        "live" to R.string.cat_live,
        "music" to R.string.cat_music,
        "gaming" to R.string.cat_gaming,
        "tech" to R.string.cat_tech,
        "news" to R.string.cat_news,
        "sports" to R.string.cat_sports
    )
    private var selectedCategory = "popular"
    private var searchLiveOnly = false
    private var libraryTab = 0 // 0=history, 1=saved, 2=subs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        setupHome()
        setupSearch()
        setupLibrary()
        setupNavigation()

        b.btnQuickStream.setOnClickListener {
            startActivity(Intent(this, StreamStudioActivity::class.java))
        }

        b.btnAbout.setOnClickListener { showAboutDialog() }

        updateAccountButton()
        b.btnAccount.setOnClickListener {
            if (AuthManager.isLoggedIn(this)) {
                AlertDialog.Builder(this)
                    .setTitle(R.string.account_dialog_title)
                    .setItems(arrayOf(getString(R.string.menu_yt_studio), getString(R.string.menu_logout))) { _, which ->
                        if (which == 0) {
                            startActivity(Intent(this, GoogleLoginActivity::class.java).apply {
                                putExtra("url", "https://studio.youtube.com/channel/UC/livestreaming")
                                putExtra("title", "YouTube Studio Live")
                            })
                        } else {
                            AuthManager.logout(this)
                            updateAccountButton()
                            loadHomeFeed(selectedCategory)
                            Toast.makeText(this, R.string.signed_out_toast, Toast.LENGTH_SHORT).show()
                        }
                    }
                    .show()
            } else {
                startActivity(Intent(this, GoogleLoginActivity::class.java))
            }
        }

        handleDeepLink(intent)
        loadHomeFeed(selectedCategory)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.dataString ?: return
        val vid = YouTubeApi.extractVideoId(data) ?: return
        openPlayer(VideoItem(vid, "", "", "", "https://i.ytimg.com/vi/$vid/hqdefault.jpg"))
    }

    private fun setupHome() {
        homeAdapter = VideoAdapter { openPlayer(it) }
        b.rvHome.layoutManager = LinearLayoutManager(this)
        b.rvHome.setHasFixedSize(false)
        b.rvHome.setItemViewCacheSize(12)
        b.rvHome.adapter = homeAdapter

        b.swipeHome.setColorSchemeColors(ContextCompat.getColor(this, R.color.accent_red))
        b.swipeHome.setOnRefreshListener { loadHomeFeed(selectedCategory) }

        buildCategoryChips()
    }

    private val categoryChipViews = LinkedHashMap<String, TextView>()

    private fun buildCategoryChips() {
        b.categoryContainer.removeAllViews()
        categoryChipViews.clear()
        val dp = resources.displayMetrics.density
        categorySpecs.forEach { (key, labelRes) ->
            val tv = TextView(this).apply {
                text = getString(labelRes)
                textSize = 13f
                setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt())
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                lp.marginEnd = (8 * dp).toInt()
                layoutParams = lp
                setBackgroundResource(R.drawable.bg_pill_button)
                setOnClickListener {
                    if (selectedCategory != key) {
                        selectedCategory = key
                        updateCategoryChips()
                        loadHomeFeed(key)
                    }
                }
            }
            categoryChipViews[key] = tv
            b.categoryContainer.addView(tv)
        }
        updateCategoryChips()
    }

    private fun updateCategoryChips() {
        val selectedBg = android.content.res.ColorStateList.valueOf(Color.WHITE)
        val normalBg = android.content.res.ColorStateList.valueOf(Color.parseColor("#272727"))
        val selectedText = Color.parseColor("#0F0F0F")
        categoryChipViews.forEach { (key, tv) ->
            val isSelected = key == selectedCategory
            tv.backgroundTintList = if (isSelected) selectedBg else normalBg
            tv.setTextColor(if (isSelected) selectedText else Color.WHITE)
        }
    }

    private val homeRequest = LatestRequest()
    private val searchRequest = LatestRequest()

    private fun loadHomeFeed(category: String) {
        b.swipeHome.isRefreshing = true
        homeRequest.submit(lifecycleScope, { MotoTubeApp.instance.api.fetchHomeFeed(category) }) { result ->
            result
                .onSuccess { videos ->
                    b.swipeHome.isRefreshing = false
                    homeAdapter.submitList(videos)
                    b.rvHome.scrollToPosition(0)
                }
                .onFailure { err ->
                    b.swipeHome.isRefreshing = false
                    Toast.makeText(
                        this@MainActivity,
                        if (err is java.io.IOException) "Ошибка сети" else "Не удалось загрузить данные",
                        Toast.LENGTH_SHORT
                    ).show()
                }
        }
    }

    private fun setupSearch() {
        searchAdapter = VideoAdapter { openPlayer(it) }
        b.rvSearch.layoutManager = LinearLayoutManager(this)
        b.rvSearch.setItemViewCacheSize(10)
        b.rvSearch.adapter = searchAdapter

        val triggerSearch = {
            val q = b.etSearch.text.toString().trim()
            if (q.isNotEmpty()) {
                hideKeyboard()
                performSearch(q)
            }
        }

        b.btnDoSearch.setOnClickListener { triggerSearch() }
        b.etSearch.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                triggerSearch()
                true
            } else false
        }

        updateSearchFilterUI()
        b.chipFilterAll.setOnClickListener {
            searchLiveOnly = false
            updateSearchFilterUI()
            val q = b.etSearch.text.toString().trim()
            if (q.isNotEmpty()) performSearch(q)
        }
        b.chipFilterLive.setOnClickListener {
            searchLiveOnly = true
            updateSearchFilterUI()
            val q = b.etSearch.text.toString().trim().ifEmpty { "прямой эфир стрим" }
            performSearch(q)
        }
    }

    private fun updateSearchFilterUI() {
        b.chipFilterAll.setTextColor(if (!searchLiveOnly) Color.WHITE else Color.parseColor("#AAAAAA"))
        b.chipFilterLive.setTextColor(if (searchLiveOnly) Color.parseColor("#FF0033") else Color.parseColor("#AAAAAA"))
    }

    private fun performSearch(query: String) {
        searchRequest.cancel()
        b.pbSearch.visibility = View.GONE
        // Direct YouTube URL paste support in search box
        YouTubeApi.extractVideoId(query)?.let { vid ->
            openPlayer(VideoItem(vid, "", "", "", "https://i.ytimg.com/vi/$vid/hqdefault.jpg"))
            return
        }

        MotoTubeApp.instance.store.addSearchQuery(query)
        b.pbSearch.visibility = View.VISIBLE
        searchRequest.submit(lifecycleScope, { MotoTubeApp.instance.api.searchVideos(query, searchLiveOnly) }) { result ->
            result
                .onSuccess { list ->
                    b.pbSearch.visibility = View.GONE
                    searchAdapter.submitList(list)
                    b.rvSearch.scrollToPosition(0)
                }
                .onFailure { err ->
                    b.pbSearch.visibility = View.GONE
                    Toast.makeText(this@MainActivity, if (err is java.io.IOException) "Ошибка сети" else "Не удалось загрузить данные", Toast.LENGTH_SHORT).show()
                }
        }
    }

    private fun setupLibrary() {
        libVideoAdapter = VideoAdapter { openPlayer(it) }
        b.rvLibrary.layoutManager = LinearLayoutManager(this)

        b.tabLibHistory.setOnClickListener {
            libraryTab = 0
            refreshLibrary()
        }
        b.tabLibSaved.setOnClickListener {
            libraryTab = 1
            refreshLibrary()
        }
        b.tabLibSubs.setOnClickListener {
            libraryTab = 2
            refreshLibrary()
        }
    }

    private fun refreshLibrary() {
        val activeColor = Color.WHITE
        val inactiveColor = Color.parseColor("#AAAAAA")
        b.tabLibHistory.setTextColor(if (libraryTab == 0) activeColor else inactiveColor)
        b.tabLibSaved.setTextColor(if (libraryTab == 1) activeColor else inactiveColor)
        b.tabLibSubs.setTextColor(if (libraryTab == 2) activeColor else inactiveColor)

        val store = MotoTubeApp.instance.store
        when (libraryTab) {
            0 -> {
                val list = store.getHistory()
                b.rvLibrary.adapter = libVideoAdapter
                libVideoAdapter.submitList(list)
                b.tvLibEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            }
            1 -> {
                val list = store.getSaved()
                b.rvLibrary.adapter = libVideoAdapter
                libVideoAdapter.submitList(list)
                b.tvLibEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            }
            2 -> {
                val subs = store.getSubscriptions()
                b.rvLibrary.adapter = SubsAdapter(subs) { sub ->
                    startActivity(Intent(this, ChannelActivity::class.java).apply {
                        putExtra("channelId", sub.channelId)
                        putExtra("channelName", sub.channelName)
                    })
                }
                b.tvLibEmpty.visibility = if (subs.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun setupNavigation() {
        b.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> {
                    showSection(b.viewHome)
                    true
                }
                R.id.nav_search -> {
                    showSection(b.viewSearch)
                    true
                }
                R.id.nav_stream -> {
                    startActivity(Intent(this, StreamStudioActivity::class.java))
                    false // Keep current tab selected when returning
                }
                R.id.nav_library -> {
                    showSection(b.viewLibrary)
                    refreshLibrary()
                    true
                }
                else -> false
            }
        }
    }

    private fun showSection(target: View) {
        b.viewHome.visibility = if (target == b.viewHome) View.VISIBLE else View.GONE
        b.viewSearch.visibility = if (target == b.viewSearch) View.VISIBLE else View.GONE
        b.viewLibrary.visibility = if (target == b.viewLibrary) View.VISIBLE else View.GONE
    }

    private fun openPlayer(video: VideoItem) {
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra("videoId", video.id)
            putExtra("title", video.title)
            putExtra("channelName", video.channelName)
            putExtra("channelId", video.channelId)
            putExtra("isLive", video.isLive)
        })
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(b.etSearch.windowToken, 0)
    }

    private fun showAboutDialog() {
        val versionName = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrDefault("1.0.0")

        AlertDialog.Builder(this)
            .setIcon(R.mipmap.ic_launcher)
            .setTitle(R.string.about_title)
            .setMessage(getString(R.string.about_body, versionName))
            .setPositiveButton(R.string.language_btn) { _, _ -> showLanguageDialog() }
            .setNeutralButton(R.string.open_github) { _, _ ->
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Santolege/MotoTubeCodex")))
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showLanguageDialog() {
        val labels = arrayOf(
            getString(R.string.lang_system),
            "English",
            "Русский",
            "Українська"
        )
        val tags = arrayOf("", "en", "ru", "uk")
        val prefs = getSharedPreferences("MotoTube_prefs", MODE_PRIVATE)
        val cur = prefs.getString("app_lang", "") ?: ""
        val checked = tags.indexOf(cur).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(R.string.language_title)
            .setSingleChoiceItems(labels, checked) { d, which ->
                val tag = tags[which]
                prefs.edit().putString("app_lang", tag).apply()
                val locales = if (tag.isBlank()) {
                    LocaleListCompat.getEmptyLocaleList()
                } else {
                    LocaleListCompat.forLanguageTags(tag)
                }
                AppCompatDelegate.setApplicationLocales(locales)
                d.dismiss()
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun updateAccountButton() {
        val logged = AuthManager.isLoggedIn(this)
        b.btnAccount.text = getString(if (logged) R.string.account_connected else R.string.sign_in)
        b.btnAccount.setTextColor(
            if (logged) Color.parseColor("#00E676") else Color.WHITE
        )
    }

    override fun onResume() {
        super.onResume()
        updateAccountButton()
        if (b.viewLibrary.visibility == View.VISIBLE) {
            refreshLibrary()
        }
    }

    private class SubsAdapter(
        private val items: List<ChannelSubscription>,
        private val onClick: (ChannelSubscription) -> Unit
    ) : RecyclerView.Adapter<SubsAdapter.VH>() {

        class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val dp = parent.resources.displayMetrics.density
            val tv = TextView(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setPadding((16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt())
                setTextColor(Color.WHITE)
                textSize = 15f
            }
            return VH(tv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.tv.text = "●  ${item.channelName}"
            holder.tv.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}

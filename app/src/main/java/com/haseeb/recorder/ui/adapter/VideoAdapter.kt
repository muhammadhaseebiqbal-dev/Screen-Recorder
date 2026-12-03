package com.haseeb.recorder.ui.adapter

import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.listitem.ListItemViewHolder
import com.haseeb.recorder.R
import com.haseeb.recorder.data.VideoFile
import com.haseeb.recorder.databinding.DialogEditTextBinding
import com.haseeb.recorder.databinding.ItemVideoBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Adapter for managing and displaying video files in the recordings list.
 */
class VideoAdapter(
    private val onVideosChanged: () -> Unit = {}
) : ListAdapter<VideoFile, ListItemViewHolder>(VideoDiffCallback()) {
    private companion object {
        const val REQUEST_DELETE_VIDEO = 1001
    }

    /*
     * Inflates the item layout and creates the ListItemViewHolder.
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ListItemViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_video, parent, false)
        return ListItemViewHolder(view)
    }

    /*
     * Binds video data and sets up click handlers on list item views.
     */
    override fun onBindViewHolder(holder: ListItemViewHolder, position: Int) {
        val video = getItem(position)
        holder.bind(position, itemCount)

        val binding = ItemVideoBinding.bind(holder.itemView)
        bindMetadata(binding, video)
        
        binding.root.setOnClickListener { openVideo(it.context, video.uri) }
        binding.btnMenu.setOnClickListener { showPopupMenu(it, video) }
    }

    /*
     * Refreshes item shapes when list items are modified or removed.
     */
    override fun onCurrentListChanged(previousList: MutableList<VideoFile>, currentList: MutableList<VideoFile>) {
        super.onCurrentListChanged(previousList, currentList)
        notifyItemRangeChanged(0, itemCount, "shape_refresh")
    }

    /*
     * Updates title, duration, date, size, quality chip, and thumbnail for the video item.
     */
    private fun bindMetadata(binding: ItemVideoBinding, video: VideoFile) {
        binding.titleText.text = video.name.removeSuffix(".mp4")

        val context = binding.root.context
        val sizeMb = video.size / (1024f * 1024f)
        val duration = String.format(Locale.US, "%02d:%02d", (video.duration / 1000) / 60, (video.duration / 1000) % 60)
        val date = SimpleDateFormat(context.getString(R.string.video_item_date_format), Locale.getDefault())
            .format(Date(video.dateAdded * 1000L))

        binding.durationText.text = duration
        binding.tvDate.text = date
        binding.tvSize.text = context.getString(R.string.video_item_size_mb_format, sizeMb)

        if (!video.qualityFps.isNullOrEmpty()) {
            binding.cardQualityFps.visibility = android.view.View.VISIBLE
            binding.tvQualityFps.text = video.qualityFps
        } else {
            binding.cardQualityFps.visibility = android.view.View.GONE
        }

        Glide.with(binding.root)
            .load(video.uri)
            .centerCrop()
            .error(R.drawable.ic_screen_record)
            .into(binding.thumbnail)
    }

    /*
     * Opens the video file in an external media player application.
     */
    private fun openVideo(context: android.content.Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, context.getString(R.string.VideoAdapter_toast_no_player), Toast.LENGTH_SHORT).show()
        }
    }

    /*
     * Displays options popup menu for rename, share, or delete actions.
     */
    private fun showPopupMenu(view: android.view.View, video: VideoFile) {
        PopupMenu(view.context, view).apply {
            menuInflater.inflate(R.menu.video_options_menu, menu)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.action_rename -> { showRenameDialog(video, view.context); true }
                    R.id.action_share -> { shareVideo(video, view.context); true }
                    R.id.action_delete -> { showDeleteDialog(video, view.context); true }
                    else -> false
                }
            }
            show()
        }
    }

    /*
     * Displays a dialog to rename the selected recording file.
     */
    private fun showRenameDialog(video: VideoFile, context: android.content.Context) {
        val binding = DialogEditTextBinding.inflate(LayoutInflater.from(context))
        binding.editText.setText(video.name.removeSuffix(".mp4"))

        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.VideoAdapter_dialog_rename_title))
            .setView(binding.root)
            .setPositiveButton(context.getString(R.string.VideoAdapter_btn_rename)) { _, _ ->
                val newName = binding.editText.text.toString().trim()
                if (newName.isNotEmpty()) {
                    try {
                        val renamed = renameVideo(context, video, "$newName.mp4")
                        if (renamed) {
                            onVideosChanged()
                        } else {
                            Toast.makeText(context, context.getString(R.string.VideoAdapter_toast_rename_failed), Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        Toast.makeText(context, context.getString(R.string.VideoAdapter_toast_rename_failed), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(context.getString(R.string.VideoAdapter_btn_cancel), null)
            .show()
    }


    private fun renameVideo(context: android.content.Context, video: VideoFile, displayName: String): Boolean {
        val uri = video.uri
        if (DocumentsContract.isDocumentUri(context, uri)) {
            return DocumentsContract.renameDocument(context.contentResolver, uri, displayName) != null
        }
        if (uri.authority == MediaStore.AUTHORITY) {
            val values = ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, displayName) }
            return context.contentResolver.update(uri, values, null, null) > 0
        }
        // FileProvider or other content/file URIs: try MediaStore update first, then file rename.
        try {
            val values = ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, displayName) }
            if (context.contentResolver.update(uri, values, null, null) > 0) return true
        } catch (_: Exception) {}
        val path = uri.path ?: return false
        val file = java.io.File(path)
        val parent = file.parentFile ?: return false
        val target = java.io.File(parent, displayName)
        if (target.exists()) return false
        return file.exists() && file.renameTo(target)
    }
    /**
     * Starts the system sharing chooser for the video.
     * Includes grant flags for the content URI.
     */
    private fun shareVideo(video: VideoFile, context: android.content.Context) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, video.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.VideoAdapter_chooser_share)))
    }

    /**
     * Displays a confirmation dialog before deleting the video.
     * Handles MediaStore deletion for various Android versions.
     */
    private fun showDeleteDialog(video: VideoFile, context: android.content.Context) {
        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.VideoAdapter_dialog_delete_title))
            .setMessage(context.getString(R.string.VideoAdapter_dialog_delete_msg))
            .setPositiveButton(context.getString(R.string.VideoAdapter_btn_delete)) { _, _ ->
                deleteVideo(video, context)
            }
            .setNegativeButton(context.getString(R.string.VideoAdapter_btn_cancel), null)
            .show()
    }

    private fun deleteVideo(video: VideoFile, context: android.content.Context) {
        try {
            val rowsDeleted = context.contentResolver.delete(video.uri, null, null)
            if (rowsDeleted <= 0) requestSystemDelete(video, context)
        } catch (securityException: SecurityException) {
            val requestStarted = requestSystemDeleteAfterSecurityException(securityException, video, context)
            if (!requestStarted) showDeleteFailedToast(context)
        } catch (e: Exception) {
            showDeleteFailedToast(context)
        }
    }

    private fun requestSystemDeleteAfterSecurityException(
        securityException: SecurityException,
        video: VideoFile,
        context: android.content.Context
    ): Boolean {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> requestSystemDelete(video, context)
            Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && securityException is RecoverableSecurityException -> {
                launchIntentSender(context, securityException.userAction.actionIntent.intentSender)
            }
            else -> false
        }
    }

    private fun requestSystemDelete(video: VideoFile, context: android.content.Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false

        return try {
            val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, listOf(video.uri))
            launchIntentSender(context, pendingIntent.intentSender)
        } catch (e: Exception) {
            false
        }
    }

    private fun launchIntentSender(context: android.content.Context, intentSender: IntentSender): Boolean {
        val activity = context as? AppCompatActivity ?: return false
        return try {
            activity.startIntentSenderForResult(intentSender, REQUEST_DELETE_VIDEO, null, 0, 0, 0)
            true
        } catch (e: IntentSender.SendIntentException) {
            false
        }
    }

    private fun showDeleteFailedToast(context: android.content.Context) {
        Toast.makeText(context, context.getString(R.string.VideoAdapter_toast_delete_failed), Toast.LENGTH_SHORT).show()
    }

    /**
     * Callback for calculating list differences.
     * Allows ListAdapter to update items efficiently with animations.
     */
    private class VideoDiffCallback : DiffUtil.ItemCallback<VideoFile>() {
        override fun areItemsTheSame(oldItem: VideoFile, newItem: VideoFile) = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: VideoFile, newItem: VideoFile) = oldItem == newItem
    }
}

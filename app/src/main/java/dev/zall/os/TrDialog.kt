package dev.zall.os

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface

/** janela de aviso que já traduz título, texto e botões (idioma do ZallOS) */
class TrDialog(ctx: Context) : AlertDialog.Builder(ctx) {
    override fun setTitle(title: CharSequence?): AlertDialog.Builder = super.setTitle(Tr.t(title))
    override fun setMessage(message: CharSequence?): AlertDialog.Builder = super.setMessage(Tr.t(message))
    override fun setPositiveButton(text: CharSequence?, l: DialogInterface.OnClickListener?): AlertDialog.Builder = super.setPositiveButton(Tr.t(text), l)
    override fun setNegativeButton(text: CharSequence?, l: DialogInterface.OnClickListener?): AlertDialog.Builder = super.setNegativeButton(Tr.t(text), l)
    override fun setNeutralButton(text: CharSequence?, l: DialogInterface.OnClickListener?): AlertDialog.Builder = super.setNeutralButton(Tr.t(text), l)
    override fun setItems(items: Array<CharSequence>?, l: DialogInterface.OnClickListener?): AlertDialog.Builder = super.setItems(items?.map { Tr.t(it.toString()) as CharSequence }?.toTypedArray(), l)
}

"""euoffice: a picture cut to a shape keeps its whole picture (Jim 2026-11-30: "cropped and the included image
underneath changes so not what i cropped, and uncropping and its empty deleted cant recover"). docs/EUOFFICE_MOUSE.md §M2.

A picture with round corners, or cut to any shape, is a shape filled with the picture here. The engine cannot crop a
fill, so opening a file cut, turned and mirrored the pixels themselves and forgot the rest: Crop was refused (a drag
stretched the picture), what was hidden could not come back, and saving wrote the cut pixels into the file, the hidden
part gone for everybody and a turned picture blurred a little more each time.

  SdrWholePicture (svx)  remembers, for every picture cut this way, the whole one and what was cut off. It is found by
                         the cut picture's own pixels, so undo, copies and duplicates need nothing more.
  opening (oox)          remembers as it cuts; and a shape filled with a picture has its crop and its turn read too.
  cropping (svx, sd)     works on it: cut again from the whole one, never past the picture's own edge.
  turning (svx)          turns the picture with its frame.
  saving (oox)           writes the whole picture, as it came, with the crop beside it, as PowerPoint does."""

EDITS = {}


def edit(rel, *items):
    EDITS.setdefault(rel, []).extend(items)


edit("engine/include/svx/svdograf.hxx",
     ("the whole picture behind one that was cut to a shape",
      "class GraphicObject;\nclass SdrGraphicLink;\n",
      """class GraphicObject;
class SdrGraphicLink;
class SdrEditView;

/** euoffice: the whole picture behind one that was cut, turned or mirrored in its pixels because it fills a shape
    (layer_crop.py). Shares are of the whole picture's width and height, as it lies in the file. */
struct SVXCORE_DLLPUBLIC SdrWholePicture
{
    Graphic maWhole;
    double mfLeft = 0, mfTop = 0, mfRight = 0, mfBottom = 0;
    Degree10 mnTurn{ 0 };
    bool mbFlipH = false, mbFlipV = false;
    /// the picture turns and is mirrored with its frame (any picture; a fill only where the file says so)
    bool mbWithShape = true;

    /// The pixels the shape shows; remembered.
    Graphic cut() const;
    /// Remembers that rShown came from this.
    void keep(const Graphic& rShown) const;
    /// What rShown was cut from. False where it is not known.
    static bool of(const Graphic& rShown, SdrWholePicture& rWhole);

    /// The same of a shape: one filled with a picture that is known.
    static bool of(const SdrObject* pObj, SdrWholePicture& rWhole);
    /// Crops such a shape by a handle taken to rTo. False where nothing changed.
    static bool crop(SdrObject& rObj, SdrHdlKind eHandle, const Point& rTo, SdrEditView& rView);
    /// After such a shape was turned: its picture turned with it.
    static void turned(SdrObject& rObj, SdrEditView& rView);
};
"""))

edit("engine/svx/source/svdraw/svdograf.cxx",
     ("… what it needs",
      "#include <svx/svdogrp.hxx>\n",
      "#include <svx/svdogrp.hxx>\n#include <svx/svdoashp.hxx> // euoffice\n#include <svx/svdundo.hxx>\n#include <svx/svdtrans.hxx>\n"
      "#include <svx/xfillit0.hxx>\n#include <map>\n#include <mutex>\n"),
     ("… how it is kept, cut, cropped and turned",
      "bool SdrGrafObj::applyCropChange(const SdrGrafCropChange& rChange)\n{\n",
      """// euoffice (layer_crop.py): pictures cut to a shape keep their whole picture
namespace
{
std::mutex g_aEuWholeMutex;
std::map<BitmapChecksum, SdrWholePicture>& euWholePictures()
{
    static std::map<BitmapChecksum, SdrWholePicture> aMap;
    return aMap;
}

// puts another picture into a shape's fill, as the one step it belongs to
void euFill(SdrObject& rObj, const Graphic& rGraphic)
{
    const XFillBitmapItem aItem{ OUString(), GraphicObject(rGraphic) };
    std::unique_ptr<XFillBitmapItem> pNamed(
        aItem.checkForUniqueItem(rObj.getSdrModelFromSdrObject()));
    rObj.SetMergedItem(pNamed ? *pNamed : aItem);
}
}

void SdrWholePicture::keep(const Graphic& rShown) const
{
    std::scoped_lock aGuard(g_aEuWholeMutex);
    euWholePictures()[rShown.GetChecksum()] = *this;
}

bool SdrWholePicture::of(const Graphic& rShown, SdrWholePicture& rWhole)
{
    const BitmapChecksum nSum = rShown.GetChecksum();
    std::scoped_lock aGuard(g_aEuWholeMutex);
    const auto it = euWholePictures().find(nSum);
    if (it == euWholePictures().end())
        return false;
    rWhole = it->second;
    return true;
}

Graphic SdrWholePicture::cut() const
{
    Graphic aShown(maWhole);
    const bool bCut = mfLeft > 0 || mfTop > 0 || mfRight > 0 || mfBottom > 0;
    if (bCut || mnTurn || mbFlipH || mbFlipV)
    {
        Bitmap aBitmap(maWhole.GetBitmap());
        if (bCut)
        {
            const Size aSize(aBitmap.GetSizePixel());
            const tools::Long nL = std::round(aSize.Width() * std::max(mfLeft, 0.0));
            const tools::Long nT = std::round(aSize.Height() * std::max(mfTop, 0.0));
            const tools::Long nR = std::round(aSize.Width() * std::max(mfRight, 0.0));
            const tools::Long nB = std::round(aSize.Height() * std::max(mfBottom, 0.0));
            // never down to nothing
            if (nL + nR < aSize.Width() && nT + nB < aSize.Height())
                aBitmap.Crop({ nL, nT, aSize.Width() - nR - 1, aSize.Height() - nB - 1 });
        }
        if (mnTurn)
            aBitmap.Rotate(mnTurn, ::Color(0x00));
        BmpMirrorFlags eMirror = BmpMirrorFlags::NONE;
        if (mbFlipH)
            eMirror |= BmpMirrorFlags::Horizontal;
        if (mbFlipV)
            eMirror |= BmpMirrorFlags::Vertical;
        if (eMirror != BmpMirrorFlags::NONE)
            aBitmap.Mirror(eMirror);
        aShown = Graphic(aBitmap);
        aShown.setOriginURL(maWhole.getOriginURL());
    }
    keep(aShown);
    return aShown;
}

bool SdrWholePicture::of(const SdrObject* pObj, SdrWholePicture& rWhole)
{
    if (!dynamic_cast<const SdrObjCustomShape*>(pObj)
        || pObj->GetMergedItem(XATTR_FILLSTYLE).GetValue() != drawing::FillStyle_BITMAP)
        return false;
    return of(pObj->GetMergedItem(XATTR_FILLBITMAP).GetGraphicObject().GetGraphic(), rWhole);
}

bool SdrWholePicture::crop(SdrObject& rObj, SdrHdlKind eHandle, const Point& rTo, SdrEditView& rView)
{
    SdrWholePicture aWhole;
    if (!of(&rObj, aWhole))
        return false;
    SdrObjCustomShape& rShape = static_cast<SdrObjCustomShape&>(rObj);
    const tools::Rectangle aOld(rShape.GetLogicRect());
    const double fWidth = aOld.getOpenWidth(), fHeight = aOld.getOpenHeight();
    if (fWidth < 1 || fHeight < 1)
        return false;

    // the frame is worked on as it lies before its turn, which is about its upper left corner
    const double fAngle = toRadians(rShape.GetGeoStat().m_nRotationAngle);
    Point aTo(rTo);
    RotatePoint(aTo, aOld.TopLeft(), sin(-fAngle), cos(-fAngle));
    const double fX = (aTo.X() - aOld.Left()) / fWidth, fY = (aTo.Y() - aOld.Top()) / fHeight;

    const bool bLeft = eHandle == SdrHdlKind::UpperLeft || eHandle == SdrHdlKind::Left || eHandle == SdrHdlKind::LowerLeft;
    const bool bRight = eHandle == SdrHdlKind::UpperRight || eHandle == SdrHdlKind::Right || eHandle == SdrHdlKind::LowerRight;
    const bool bTop = eHandle == SdrHdlKind::UpperLeft || eHandle == SdrHdlKind::Upper || eHandle == SdrHdlKind::UpperRight;
    const bool bBottom = eHandle == SdrHdlKind::LowerLeft || eHandle == SdrHdlKind::Lower || eHandle == SdrHdlKind::LowerRight;

    // what is cut off at each side as it is seen, the picture mirrored or not
    const bool bH = aWhole.mbFlipH, bV = aWhole.mbFlipV;
    double& rL = bH ? aWhole.mfRight : aWhole.mfLeft;
    double& rR = bH ? aWhole.mfLeft : aWhole.mfRight;
    double& rT = bV ? aWhole.mfBottom : aWhole.mfTop;
    double& rB = bV ? aWhole.mfTop : aWhole.mfBottom;
    const double fSeenX = 1 - rL - rR, fSeenY = 1 - rT - rB;
    if (fSeenX <= 0 || fSeenY <= 0)
        return false;

    // each edge as a share of the frame; out to the picture's own edge and no further, and never past the other side
    const double fLeast = 0.02;
    double fL = 0, fR = 1, fT = 0, fB = 1;
    if (bLeft)
        fL = std::min(std::max(fX, std::min(-rL / fSeenX, 0.0)), 1 - fLeast);
    if (bRight)
        fR = std::max(std::min(fX, 1 + std::max(rR / fSeenX, 0.0)), fLeast);
    if (bTop)
        fT = std::min(std::max(fY, std::min(-rT / fSeenY, 0.0)), 1 - fLeast);
    if (bBottom)
        fB = std::max(std::min(fY, 1 + std::max(rB / fSeenY, 0.0)), fLeast);
    if (fL == 0 && fR == 1 && fT == 0 && fB == 1)
        return false;

    rL += fL * fSeenX;
    rR += (1 - fR) * fSeenX;
    rT += fT * fSeenY;
    rB += (1 - fB) * fSeenY;
    // all of it back is all of it, not a hair less
    for (double* p : { &aWhole.mfLeft, &aWhole.mfTop, &aWhole.mfRight, &aWhole.mfBottom })
        if (std::abs(*p) < 1e-6)
            *p = 0;

    Point aCorner(aOld.Left() + basegfx::fround<tools::Long>(fL * fWidth),
                  aOld.Top() + basegfx::fround<tools::Long>(fT * fHeight));
    RotatePoint(aCorner, aOld.TopLeft(), sin(fAngle), cos(fAngle));
    const tools::Rectangle aNew(aCorner, Size(basegfx::fround<tools::Long>((fR - fL) * fWidth) + 1,
                                              basegfx::fround<tools::Long>((fB - fT) * fHeight) + 1));

    if (rView.IsUndoEnabled())
    {
        rView.AddUndo(rView.GetModel().GetSdrUndoFactory().CreateUndoGeoObject(rObj));
        rView.AddUndo(rView.GetModel().GetSdrUndoFactory().CreateUndoAttrObject(rObj));
    }
    euFill(rObj, aWhole.cut());
    rShape.SetLogicRect(aNew);
    return true;
}

void SdrWholePicture::turned(SdrObject& rObj, SdrEditView& rView)
{
    SdrWholePicture aWhole;
    if (!of(&rObj, aWhole) || !aWhole.mbWithShape)
        return;
    const Degree10 nTurn = to<Degree10>(static_cast<SdrObjCustomShape&>(rObj).GetGeoStat().m_nRotationAngle);
    if (nTurn == aWhole.mnTurn)
        return;
    if (rView.IsUndoEnabled())
        rView.AddUndo(rView.GetModel().GetSdrUndoFactory().CreateUndoAttrObject(rObj));
    aWhole.mnTurn = nTurn;
    euFill(rObj, aWhole.cut());
}

bool SdrGrafObj::applyCropChange(const SdrGrafCropChange& rChange)
{
"""))

edit("engine/svx/source/svdraw/svddrgmt.cxx",
     ("cropping a picture cut to a shape works on the whole picture",
      "    if(!pObj)\n    {\n        return false;\n    }\n\n    // no undo for external needed, done there\n",
      "    if(!pObj)\n    {\n"
      "        // euoffice: a picture cut to a shape (svdograf.hxx, SdrWholePicture)\n"
      "        SdrWholePicture aWhole;\n"
      "        if (pSdrObject && SdrWholePicture::of(pSdrObject, aWhole))\n        {\n"
      "            const bool bEuUndo(getSdrDragView().IsUndoEnabled());\n"
      "            if (bEuUndo)\n                getSdrDragView().BegUndo(ImpGetDescriptionStr(STR_DragMethCrop));\n"
      "            const bool bDone = SdrWholePicture::crop(*pSdrObject, GetDragHdlKind(), DragStat().GetNow(), getSdrDragView());\n"
      "            if (bEuUndo)\n                getSdrDragView().EndUndo();\n"
      "            return bDone;\n        }\n"
      "        return false;\n    }\n\n    // no undo for external needed, done there\n"))

edit("engine/svx/source/svdraw/svdmrkv.cxx",
     ("the crop's handles on a picture cut to a shape",
      "            mpMarkedObj->addCropHandles(maHdlList);\n",
      "            mpMarkedObj->addCropHandles(maHdlList);\n"
      "            if (SdrWholePicture aEuWhole; maHdlList.GetHdlCount() == nSiz0 && SdrWholePicture::of(mpMarkedObj, aEuWhole)) // euoffice\n"
      "                static_cast<const SdrTextObj*>(mpMarkedObj)->SdrTextObj::AddToHdlList(maHdlList);\n"),
     ("… what it needs",
      "#include <svx/xfillit0.hxx>\n",
      "#include <svx/xfillit0.hxx>\n#include <svx/svdograf.hxx> // euoffice\n"))

edit("engine/svx/source/svdraw/svdedtv1.cxx",
     ("a picture cut to a shape turns with its frame",
      "            pO->Rotate(rRef,nAngle,nSin,nCos);\n",
      "            pO->Rotate(rRef,nAngle,nSin,nCos);\n            SdrWholePicture::turned(*pO, *this); // euoffice\n"),
     ("… about its own middle too",
      "        pO->Rotate(pO->GetSnapRect().Center(), nAngle, nSin, nCos);\n",
      "        pO->Rotate(pO->GetSnapRect().Center(), nAngle, nSin, nCos);\n        SdrWholePicture::turned(*pO, *this); // euoffice\n"),
     ("… what it needs",
      "#include <svx/svdopath.hxx>\n",
      "#include <svx/svdopath.hxx>\n#include <svx/svdograf.hxx> // euoffice\n"))

edit("engine/sd/source/ui/view/drviews7.cxx",
     ("Crop is offered for a picture cut to a shape",
      "    if( !bSingleGraphicSelected )\n    {\n        rSet.DisableItem (SID_OBJECT_CROP);\n",
      "    if( !bSingleGraphicSelected )\n    {\n"
      "        SdrWholePicture aEuWhole; // euoffice\n"
      "        if (rMarkList.GetMarkCount() != 1 || !SdrWholePicture::of(rMarkList.GetMark(0)->GetMarkedSdrObj(), aEuWhole))\n"
      "            rSet.DisableItem (SID_OBJECT_CROP);\n"))

edit("engine/oox/source/drawingml/fillproperties.cxx",
     ("… what it needs",
      "#include <vcl/bitmap/BitmapMonochromeFilter.hxx>\n",
      "#include <vcl/bitmap/BitmapMonochromeFilter.hxx>\n#include <svx/svdograf.hxx> // euoffice\n"),
     ("the whole picture is remembered as it is cut (euoffice)",
      "Reference< XGraphic > lclMirrorGraphic(",
      """// euoffice (layer_crop.py): cut, turned and mirrored as below, with the whole picture remembered
Reference<XGraphic> lclEuCut(const Reference<XGraphic>& xGraphic, const std::optional<geometry::IntegerRectangle2D>& oSrcRect,
                             Degree10 nTurn, bool bFlipH, bool bFlipV, bool bWithShape)
{
    SdrWholePicture aWhole;
    aWhole.maWhole = ::Graphic(xGraphic);
    if (oSrcRect)
    {
        const double fAll = MAX_PERCENT;
        const auto seen = [](sal_Int32 a, sal_Int32 b) { return std::max<sal_Int32>(a, 0) + std::max<sal_Int32>(b, 0) < MAX_PERCENT; };
        if (seen(oSrcRect->X1, oSrcRect->X2) && seen(oSrcRect->Y1, oSrcRect->Y2))
        {
            aWhole.mfLeft = oSrcRect->X1 / fAll;
            aWhole.mfTop = oSrcRect->Y1 / fAll;
            aWhole.mfRight = oSrcRect->X2 / fAll;
            aWhole.mfBottom = oSrcRect->Y2 / fAll;
        }
    }
    aWhole.mnTurn = nTurn;
    aWhole.mbFlipH = bFlipH;
    aWhole.mbFlipV = bFlipV;
    aWhole.mbWithShape = bWithShape;
    return aWhole.cut().GetXGraphic();
}

Reference< XGraphic > lclMirrorGraphic("""),
     ("… a picture",
      "                    if (aGraphCrop.Left > 0 || aGraphCrop.Right > 0 || aGraphCrop.Top > 0 || aGraphCrop.Bottom > 0)\n"
      "                        xGraphic = lclCropGraphic(xGraphic, CropQuotientsFromSrcRect(oClipRect));\n",
      "                    // euoffice: where it can be remembered whole, all of it is done in one, below\n"
      "                    if ((mbIsExtruded || eColorMode == ColorMode_GREYS) && (aGraphCrop.Left > 0 || aGraphCrop.Right > 0 || aGraphCrop.Top > 0 || aGraphCrop.Bottom > 0))\n"
      "                        xGraphic = lclCropGraphic(xGraphic, CropQuotientsFromSrcRect(oClipRect));\n"),
     ("… a picture: cut, turned and mirrored in one",
      "            // It is a bitmap filled and rotated graphic.\n",
      "            const bool bEuWhole = !mbIsExtruded && eColorMode != ColorMode_GREYS; // euoffice\n"
      "            if (bEuWhole)\n            {\n"
      "                Degree10 nEuTurn(0);\n"
      "                if (rPropMap.hasProperty(PROP_RotateAngle))\n"
      "                    nEuTurn = Degree10(rPropMap.getProperty(PROP_RotateAngle).get<tools::Long>() / 10);\n"
      "                xGraphic = lclEuCut(xGraphic, maBlipProps.moClipRect, nEuTurn, bFlipH, bFlipV, true);\n"
      "            }\n\n"
      "            // It is a bitmap filled and rotated graphic.\n"),
     ("… and not again",
      "            if(rPropMap.hasProperty(PROP_RotateAngle) && !mbIsExtruded)\n",
      "            if(rPropMap.hasProperty(PROP_RotateAngle) && !mbIsExtruded && !bEuWhole)\n"),
     ("… nor mirrored again",
      "            if((bFlipH || bFlipV) && !mbIsExtruded)\n                xGraphic = lclMirrorGraphic(",
      "            if((bFlipH || bFlipV) && !mbIsExtruded && !bEuWhole)\n                xGraphic = lclMirrorGraphic("),
     ("a shape filled with a picture: the crop and the turn are read too",
      "                if (xGraphic.is())\n                {\n"
      "                    if (maBlipProps.moColorEffect.value_or(XML_TOKEN_INVALID) == XML_grayscl)\n"
      "                        xGraphic = lclGreysScaleGraphic(xGraphic);\n",
      "                if (xGraphic.is())\n                {\n"
      "                    if (maBlipProps.moColorEffect.value_or(XML_TOKEN_INVALID) == XML_grayscl)\n"
      "                        xGraphic = lclGreysScaleGraphic(xGraphic);\n\n"
      "                    // euoffice: upstream reads neither, so a crop showed as the whole picture squeezed\n"
      "                    if (bIsCustomShape && maBlipProps.moBitmapMode.value_or(XML_TOKEN_INVALID) == XML_stretch && !maBlipProps.moFillRect.value_or(geometry::IntegerRectangle2D()).X1\n"
      "                        && !maBlipProps.moFillRect.value_or(geometry::IntegerRectangle2D()).X2 && !maBlipProps.moFillRect.value_or(geometry::IntegerRectangle2D()).Y1\n"
      "                        && !maBlipProps.moFillRect.value_or(geometry::IntegerRectangle2D()).Y2)\n"
      "                    {\n"
      "                        const bool bWith = maBlipProps.moRotateWithShape.value_or(false);\n"
      "                        const bool bCrop = maBlipProps.moClipRect && (maBlipProps.moClipRect->X1 || maBlipProps.moClipRect->X2 || maBlipProps.moClipRect->Y1 || maBlipProps.moClipRect->Y2);\n"
      "                        Degree10 nEuTurn(0);\n"
      "                        if (bWith && rPropMap.hasProperty(PROP_RotateAngle))\n"
      "                            nEuTurn = Degree10(rPropMap.getProperty(PROP_RotateAngle).get<tools::Long>() / 10);\n"
      "                        if (bCrop || bWith)\n"
      "                            xGraphic = lclEuCut(xGraphic, maBlipProps.moClipRect, nEuTurn, bWith && bFlipH, bWith && bFlipV, bWith);\n"
      "                    }\n"))

edit("engine/oox/source/export/drawingml.cxx",
     ("… what it needs",
      "#include <svx/svdoashp.hxx>\n",
      "#include <svx/svdoashp.hxx>\n#include <svx/svdograf.hxx> // euoffice\n"),
     ("a picture cut to a shape is written whole, with its crop beside it",
      "    if (!rxGraphic.is() )\n        return;\n\n    mpFS->startElementNS(nXmlNamespace , XML_blipFill, XML_rotWithShape, \"0\");\n",
      """    if (!rxGraphic.is() )
        return;

    // euoffice (svdograf.hxx): not the pixels left after cutting, which would lose the rest for good
    BitmapMode eEuMode(BitmapMode_NO_REPEAT);
    if (bWriteMode && GetProperty(rXPropSet, u"FillBitmapMode"_ustr))
        mAny >>= eEuMode;
    SdrWholePicture aEuWhole;
    if (eEuMode == BitmapMode_STRETCH && GetProperty(rXPropSet, u"CustomShapeGeometry"_ustr)
        && SdrWholePicture::of(Graphic(rxGraphic), aEuWhole))
    {
        mpFS->startElementNS(nXmlNamespace, XML_blipFill, XML_rotWithShape, aEuWhole.mbWithShape ? "1" : "0");
        WriteXGraphicBlip(rXPropSet, aEuWhole.maWhole.GetXGraphic(), bRelPathToMedia);
        const auto share = [](double f) { return OString::number(sal_Int32(std::round(f * 100000))); };
        mpFS->singleElementNS(XML_a, XML_srcRect, XML_l, share(aEuWhole.mfLeft), XML_t, share(aEuWhole.mfTop),
                              XML_r, share(aEuWhole.mfRight), XML_b, share(aEuWhole.mfBottom));
        mpFS->startElementNS(XML_a, XML_stretch);
        mpFS->singleElementNS(XML_a, XML_fillRect);
        mpFS->endElementNS(XML_a, XML_stretch);
        mpFS->endElementNS(nXmlNamespace, XML_blipFill);
        return;
    }

    mpFS->startElementNS(nXmlNamespace , XML_blipFill, XML_rotWithShape, "0");
"""))

edit("browser/src/control/Control.NotebookbarImpress.js",
     ("Crop in the Shape tab (a picture cut to a shape)",
      "\t\t\t{ type: 'separator', id: 'shape-leavegroup-break', orientation: 'vertical' },\n",
      "\t\t\t{ type: 'separator', id: 'shape-leavegroup-break', orientation: 'vertical' },\n"
      "\t\t\t{\n\t\t\t\t'id': 'shape-crop',\n\t\t\t\t'type': 'bigtoolitem',\n\t\t\t\t'text': _UNO('.uno:Crop'),\n"
      "\t\t\t\t'command': '.uno:Crop', // euoffice: greyed on a shape without a picture\n"
      "\t\t\t\t'accessibility': { focusBack: true, combination: 'CR', de: null }\n\t\t\t},\n"))

import { Link } from "react-router-dom";
import BookModel from "../../models/BookModel";
import { LoanPolicySummary } from "../../models/LoanPolicySummary";
import { LeaveAReview } from "../Utils/LeaveAReview";
import React from "react";


interface CheckoutBoxProps {
    book?: BookModel;
    mobile: boolean;
    loanPolicy?: LoanPolicySummary;
    loanError?: string;
    isAuthenticated?: boolean;
    isCheckedOut: boolean;
    checkoutBook: () => void;
    isReviewLeft: boolean;
    submitReview: (rating: number, description: string) => void;
}

export const CheckoutAndReviewBox: React.FC<CheckoutBoxProps> = (props) => {

    function buttonRender() {
        if (props.isAuthenticated) {
            if (!props.isCheckedOut && (props.loanPolicy?.remainingCapacity ?? 0) > 0) {
                return (<button onClick={() => props.checkoutBook()} className='btn btn-success btn-lg'>Checkout</button>)
            } else if (props.isCheckedOut) {
                return (<p><b>Book checked out. Enjoy!</b></p>)
            } else if (props.loanPolicy) {
                return (<p className='text-danger'>Too many books checked out.</p>)
            }
            return null;
        }
        return (<Link to={'/login'} className='btn btn-success btn-lg'>Sign in</Link>)
    }

    function reviewRender() {
        if (props.isAuthenticated && !props.isReviewLeft) {
            return(
                <p>
                    <LeaveAReview submitReview={props.submitReview}/>
                </p>
            )
        } else if (props.isAuthenticated && props.isReviewLeft) {
            return(
                <p>
                    <b>Thank you for your review!</b>
                </p>
            )
        }
        return (
            <div>
                <hr/>
                <p>Sign in to be able to leave a review.</p>
            </div>
        )
    }

    return (
        <div className={props.mobile ? 'card d-flex mt-5' : 'card col-3 container d-flex mb-5'}>
            <div className='card-body container'>
                <div className='mt-3'>
                    {props.isAuthenticated && props.loanPolicy && <>
                        <p><b>{props.loanPolicy.activeLoans}/{props.loanPolicy.maxActiveLoans}</b> books checked out</p>
                        <p>{props.loanPolicy.remainingCapacity} remaining · {props.loanPolicy.loanDays}-day loan period</p>
                    </>}
                    <hr />
                    {props.book && props.book.copiesAvailable && props.book.copiesAvailable > 0 ?
                        <h4 className='text-success'>
                            Available
                        </h4>
                        :
                        <h4 className='text-danger'>
                            Wait List
                        </h4>
                    }
                    <div className='row'>
                        <p className='col-6 lead'>
                            <b>{props.book?.copies} </b>
                            copies
                        </p>
                        <p className='col-6 lead'>
                            <b>{props.book?.copiesAvailable} </b>
                            available
                        </p>
                    </div>
                </div>
                {buttonRender()}
                {props.loanError && <p role="alert">{props.loanError}</p>}
                <hr />
                <p className='mt-3'>
                    This number can change until placing order has been complete.
                </p>
                {reviewRender()}
            </div>
        </div>
    );
}